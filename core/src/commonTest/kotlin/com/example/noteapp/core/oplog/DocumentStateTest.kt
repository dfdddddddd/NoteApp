package com.example.noteapp.core.oplog

import com.example.noteapp.core.ACTOR_A
import com.example.noteapp.core.ACTOR_B
import com.example.noteapp.core.common.ObjectId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DocumentStateTest {

    private val page = ObjectId("page000000000001")
    private val strokeA = ObjectId("stroke0000000001")
    private val strokeB = ObjectId("stroke0000000002")

    private fun create(
        lamport: Long,
        actor: com.example.noteapp.core.common.ActorId = ACTOR_A,
        target: ObjectId,
        type: String,
        fields: Map<String, FieldValue> = emptyMap(),
    ) = Operation.CreateObject(OpId(lamport, actor), null, target, type, fields)

    private fun set(
        lamport: Long,
        actor: com.example.noteapp.core.common.ActorId = ACTOR_A,
        target: ObjectId,
        field: String,
        value: FieldValue,
    ) = Operation.SetField(OpId(lamport, actor), null, target, field, value)

    @Test
    fun createMakesObjectExistWithItsType() {
        val state = DocumentState()
        state.apply(create(1, target = page, type = "page"))

        assertTrue(state.exists(page))
        assertEquals("page", state.typeOf(page))
        assertFalse(state.isDeleted(page))
    }

    @Test
    fun higherStampWinsRegardlessOfApplyOrder() {
        val older = set(5, ACTOR_A, page, "title", FieldValue.Text("old"))
        val newer = set(9, ACTOR_A, page, "title", FieldValue.Text("new"))

        val forwards = DocumentState().apply { apply(older); apply(newer) }
        val backwards = DocumentState().apply { apply(newer); apply(older) }

        assertEquals(FieldValue.Text("new"), forwards.field(page, "title"))
        assertEquals(FieldValue.Text("new"), backwards.field(page, "title"))
    }

    @Test
    fun equalCounterIsBrokenByActorId() {
        val fromA = set(7, ACTOR_A, page, "title", FieldValue.Text("from A"))
        val fromB = set(7, ACTOR_B, page, "title", FieldValue.Text("from B"))

        val one = DocumentState().apply { apply(fromA); apply(fromB) }
        val other = DocumentState().apply { apply(fromB); apply(fromA) }

        // ACTOR_B sorts after ACTOR_A, so B wins on both devices.
        assertEquals(FieldValue.Text("from B"), one.field(page, "title"))
        assertEquals(one.field(page, "title"), other.field(page, "title"))
    }

    @Test
    fun reapplyingAnOperationChangesNothing() {
        val state = DocumentState()
        val operation = set(3, target = page, field = "title", value = FieldValue.Text("hello"))
        assertTrue(state.apply(create(1, target = page, type = "page")))
        assertTrue(state.apply(operation))

        val hashAfterFirst = state.contentHash()
        assertFalse(state.apply(operation), "re-applying an operation reported a change")
        assertEquals(hashAfterFirst, state.contentHash())
    }

    /**
     * A transport is allowed to deliver a field write before the create it belongs to. The reducer
     * must hold it rather than drop it, or merging over an unordered channel would lose edits.
     */
    @Test
    fun fieldWriteArrivingBeforeItsCreateIsKept() {
        val state = DocumentState()
        state.apply(set(4, target = strokeA, field = "brush", value = FieldValue.Text("pen")))

        assertFalse(state.exists(strokeA), "object should not exist before its create arrives")
        assertEquals(FieldValue.Text("pen"), state.field(strokeA, "brush"))

        state.apply(create(2, target = strokeA, type = "stroke"))
        assertTrue(state.exists(strokeA))
        assertEquals(FieldValue.Text("pen"), state.field(strokeA, "brush"))
    }

    @Test
    fun deletionIsAnOrdinaryFieldAndIsReversible() {
        val state = DocumentState()
        state.apply(create(1, target = page, type = "page"))
        state.apply(set(2, target = page, field = StructuralFields.DELETED, value = FieldValue.Bool(true)))
        assertTrue(state.isDeleted(page))

        state.apply(set(3, target = page, field = StructuralFields.DELETED, value = FieldValue.Bool(false)))
        assertFalse(state.isDeleted(page))
    }

    @Test
    fun childrenAreOrderedByFractionalIndexThenId() {
        val state = DocumentState()
        state.apply(create(1, target = page, type = "page"))
        // strokeB gets the earlier key, so it must come first despite its later id.
        state.apply(
            create(
                2,
                target = strokeB,
                type = "stroke",
                fields = mapOf(
                    StructuralFields.PARENT to FieldValue.Ref(page),
                    StructuralFields.ORDER to FieldValue.Order(FractionalIndex("3")),
                ),
            ),
        )
        state.apply(
            create(
                3,
                target = strokeA,
                type = "stroke",
                fields = mapOf(
                    StructuralFields.PARENT to FieldValue.Ref(page),
                    StructuralFields.ORDER to FieldValue.Order(FractionalIndex("7")),
                ),
            ),
        )

        assertEquals(listOf(strokeB, strokeA), state.children(page))
    }

    @Test
    fun deletedAndUncreatedChildrenAreHidden() {
        val state = DocumentState()
        state.apply(create(1, target = page, type = "page"))
        state.apply(
            create(
                2,
                target = strokeA,
                type = "stroke",
                fields = mapOf(StructuralFields.PARENT to FieldValue.Ref(page)),
            ),
        )
        // strokeB is parented but never created.
        state.apply(set(3, target = strokeB, field = StructuralFields.PARENT, value = FieldValue.Ref(page)))

        assertEquals(listOf(strokeA), state.children(page))
        assertEquals(setOf(strokeA, strokeB), state.allChildren(page).toSet())

        state.apply(set(4, target = strokeA, field = StructuralFields.DELETED, value = FieldValue.Bool(true)))
        assertEquals(emptyList(), state.children(page))
    }

    @Test
    fun reparentingMovesTheChildAndRefreshesBothParents() {
        val otherPage = ObjectId("page000000000002")
        val state = DocumentState()
        state.apply(create(1, target = page, type = "page"))
        state.apply(create(2, target = otherPage, type = "page"))
        state.apply(
            create(
                3,
                target = strokeA,
                type = "stroke",
                fields = mapOf(StructuralFields.PARENT to FieldValue.Ref(page)),
            ),
        )
        assertEquals(listOf(strokeA), state.children(page))

        state.apply(
            set(4, target = strokeA, field = StructuralFields.PARENT, value = FieldValue.Ref(otherPage)),
        )
        assertEquals(emptyList(), state.children(page))
        assertEquals(listOf(strokeA), state.children(otherPage))
    }

    @Test
    fun clearingAFieldHidesItFromReads() {
        val state = DocumentState()
        state.apply(create(1, target = page, type = "page"))
        state.apply(set(2, target = page, field = "title", value = FieldValue.Text("x")))
        state.apply(set(3, target = page, field = "title", value = FieldValue.Absent))

        assertNull(state.field(page, "title"))
        // The register itself survives, because its stamp still has to win future comparisons.
        assertEquals(FieldValue.Absent, state.register(page, "title")?.value)
    }

    @Test
    fun highestOpIdTracksTheGreatestStampSeen() {
        val state = DocumentState()
        state.apply(set(4, ACTOR_A, page, "a", FieldValue.Bool(true)))
        state.apply(set(2, ACTOR_B, page, "b", FieldValue.Bool(true)))
        assertEquals(OpId(4, ACTOR_A), state.highestOpId)
    }

    @Test
    fun unsupportedOperationsAreRetainedButDoNotAffectState() {
        val state = DocumentState()
        state.apply(create(1, target = page, type = "page"))
        val hashBefore = state.contentHash()

        val unknown = Operation.Unsupported(
            id = OpId(2, ACTOR_A),
            tx = null,
            kind = "reshapeFromTheFuture",
            raw = kotlinx.serialization.json.buildJsonObject {
                put("k", kotlinx.serialization.json.JsonPrimitive("reshapeFromTheFuture"))
                put("id", kotlinx.serialization.json.JsonPrimitive("2@${ACTOR_A.value}"))
            },
        )
        assertFalse(state.apply(unknown), "an unsupported operation must not change state")
        assertEquals(hashBefore, state.contentHash())
        assertEquals(listOf(unknown), state.unsupportedOperations)
    }

    /**
     * The list of children is kept in order as the document changes, not sorted again each time.
     * Whatever happens in between, it has to be what sorting from nothing gives.
     */
    @Test
    fun theChildrenKeptInOrderAreThoseOfAFreshCopy() {
        val random = kotlin.random.Random(7)
        val pages = listOf(page, ObjectId("page000000000002"))
        val state = DocumentState()
        val applied = mutableListOf<Operation>()
        val strokes = mutableListOf<ObjectId>()
        fun order() = FieldValue.Order(FractionalIndex.ofOrdinal(random.nextLong(1, 40)))
        var lamport = 1L
        repeat(1_500) { step ->
            val some = strokes.randomOrNull(random)
            val kind = random.nextInt(10)
            val operation = when {
                kind < 4 || some == null -> {
                    val id = ObjectId("stroke" + step.toString().padStart(10, '0')).also { strokes += it }
                    val fields = mapOf(StructuralFields.PARENT to FieldValue.Ref(pages.random(random)), StructuralFields.ORDER to order())
                    create(lamport++, target = id, type = if (random.nextInt(5) == 0) "image" else "stroke", fields = if (random.nextInt(8) == 0) fields - StructuralFields.ORDER else fields)
                }
                kind < 6 -> set(lamport++, target = some, field = StructuralFields.DELETED, value = FieldValue.Bool(random.nextBoolean()))
                kind < 8 -> set(lamport++, target = some, field = StructuralFields.ORDER, value = order())
                kind == 8 -> set(lamport++, target = some, field = StructuralFields.PARENT, value = FieldValue.Ref(pages.random(random)))
                // Moved before it is made, as another device's changes can arrive.
                else -> set(lamport++, target = ObjectId("stroke" + (step + 3).toString().padStart(10, '0')), field = StructuralFields.PARENT, value = FieldValue.Ref(page))
            }
            state.apply(operation)
            applied += operation
            if (random.nextInt(4) == 0) {
                val fresh = DocumentState().apply { applyAll(applied) }
                for (parent in pages) {
                    assertEquals(fresh.children(parent), state.children(parent), "after ${applied.size} changes")
                    for (type in listOf("stroke", "image")) {
                        assertEquals(fresh.children(parent).filter { fresh.typeOf(it) == type }, state.children(parent, type), "$type after ${applied.size} changes")
                    }
                    assertEquals(state.children(parent), state.children(parent, listOf("image", "stroke")))
                }
                for (type in listOf("stroke", "image")) assertEquals(
                    state.objectIds().count { state.typeOf(it) == type && !state.isDeleted(it) }, state.countLive(type), "$type after ${applied.size} changes",
                )
            }
        }
    }

    @Test
    fun aListOfChildrenOnceGivenOutStaysAsItWas() {
        val state = DocumentState()
        fun add(at: Long, id: ObjectId) = state.apply(create(at, target = id, type = "stroke", fields = mapOf(
            StructuralFields.PARENT to FieldValue.Ref(page), StructuralFields.ORDER to FieldValue.Order(FractionalIndex.ofOrdinal(at)))))
        add(1, strokeA)
        val before = state.children(page)
        add(2, strokeB)
        assertEquals(listOf(strokeA), before)
        assertEquals(listOf(strokeA, strokeB), state.children(page))
    }

    /** Two devices making the same thing as something else: the earlier one has it, whenever it arrives. */
    @Test
    fun anObjectThatTurnsOutToBeOfAnotherTypeIsListedUnderThat() {
        val state = DocumentState()
        val under = mapOf(StructuralFields.PARENT to FieldValue.Ref(page))
        state.apply(create(5, target = strokeA, type = "stroke", fields = under))
        assertEquals(listOf(strokeA), state.children(page, "stroke"))
        state.apply(create(2, target = strokeA, type = "image", fields = under))
        assertEquals(emptyList(), state.children(page, "stroke"))
        assertEquals(listOf(strokeA), state.children(page, "image"))
        assertEquals(0 to 1, state.countLive("stroke") to state.countLive("image"))
    }

    @Test
    fun aNoteReadFromItsSnapshotKnowsHowMuchIsInIt() {
        val state = DocumentState()
        state.apply(create(1, target = strokeA, type = "stroke"))
        state.apply(create(2, target = strokeB, type = "stroke"))
        state.apply(set(3, target = strokeB, field = StructuralFields.DELETED, value = FieldValue.Bool(true)))
        val opened = DocumentState().apply { restore(state.export()) }
        assertEquals(1, opened.countLive("stroke"))
        opened.apply(set(4, target = strokeB, field = StructuralFields.DELETED, value = FieldValue.Bool(false)))
        assertEquals(2, opened.countLive("stroke"))
    }

    @Test
    fun whatHasChangedSinceIsKnownForAWhile() {
        val state = DocumentState()
        state.apply(create(1, target = strokeA, type = "stroke"))
        val then = state.appliedOperations
        assertEquals(emptySet(), state.changedSince(then))
        state.apply(create(2, target = strokeB, type = "stroke"))
        state.apply(set(3, target = strokeB, field = "title", value = FieldValue.Text("b")))
        // Older than what is there: it changes nothing.
        state.apply(set(1, target = strokeB, field = "title", value = FieldValue.Text("a")))
        assertEquals(setOf(strokeB), state.changedSince(then))
        assertEquals(setOf(strokeA, strokeB), state.changedSince(0))
        for (i in 0L..999L) {
            val at = state.appliedOperations
            state.apply(set(10 + i, target = if (i % 2 == 0L) strokeA else strokeB, field = "title", value = FieldValue.Text("$i")))
            assertEquals(setOf(if (i % 2 == 0L) strokeA else strokeB), state.changedSince(at))
        }
        assertNull(state.changedSince(then), "it cannot know that any more, and has to say so")
    }

    @Test
    fun anObjectKnowsWhenItWasLastChanged() {
        val state = DocumentState()
        state.apply(create(1, target = strokeA, type = "stroke"))
        state.apply(create(2, target = strokeB, type = "stroke"))
        val mark = state.appliedOperations
        assertTrue(state.lastChangeOf(strokeA) <= mark)

        state.apply(set(3, target = strokeA, field = "brush", value = FieldValue.Text("thick")))
        assertTrue(state.lastChangeOf(strokeA) > mark)
        assertTrue(state.lastChangeOf(strokeB) <= mark)
        // One that comes too late to count changes nothing.
        val again = state.appliedOperations
        state.apply(set(2, target = strokeA, field = "brush", value = FieldValue.Text("thin")))
        assertTrue(state.lastChangeOf(strokeA) <= again)
    }

    /** One that was written to before it was there: making it is a change of its own. */
    @Test
    fun anObjectThatArrivesAfterItsFieldsHasChangedThen() {
        val state = DocumentState()
        val late = ObjectId("late000000000001")
        state.apply(set(5, target = late, field = "title", value = FieldValue.Text("early")))
        val written = state.lastChangeOf(late)
        state.apply(create(1, target = late, type = "stroke"))
        assertTrue(state.lastChangeOf(late) > written)
    }
}
