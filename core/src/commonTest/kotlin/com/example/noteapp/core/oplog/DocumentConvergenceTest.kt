package com.example.noteapp.core.oplog

import com.example.noteapp.core.ACTOR_A
import com.example.noteapp.core.ACTOR_B
import com.example.noteapp.core.ACTOR_C
import com.example.noteapp.core.common.ActorId
import com.example.noteapp.core.common.Base62
import com.example.noteapp.core.common.ObjectId
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The central claim of the document model: devices holding the same set of operations materialise
 * the same document, no matter what order those operations arrived in.
 *
 * Milestone 13 (real-time collaboration) is only a transport problem *if* this holds. These tests
 * are therefore the ones that would have to fail before the architecture needs rethinking, so they
 * are written as property tests over randomised histories rather than as a handful of examples.
 */
class DocumentConvergenceTest {

    @Test
    fun randomHistoriesConvergeUnderEveryPermutation() {
        repeat(30) { seed ->
            val operations = randomHistory(Random(seed), actorCount = 3, operationCount = 400)

            val reference = DocumentState().also { it.applyAll(operations) }
            val referenceExport = reference.export()
            val referenceHash = reference.contentHash()

            repeat(5) { shuffleIndex ->
                val shuffled = operations.shuffled(Random(seed * 31 + shuffleIndex))
                val candidate = DocumentState().also { it.applyAll(shuffled) }

                assertEquals(
                    referenceHash,
                    candidate.contentHash(),
                    "seed $seed permutation $shuffleIndex: content hash diverged",
                )
                assertEquals(
                    referenceExport,
                    candidate.export(),
                    "seed $seed permutation $shuffleIndex: materialised state diverged",
                )
            }
        }
    }

    /** Document order must also be identical, not just field values. */
    @Test
    fun childOrderConvergesUnderEveryPermutation() {
        repeat(20) { seed ->
            val random = Random(seed + 7_000)
            val parent = ObjectId("parent0000000001")
            val operations = mutableListOf<Operation>()
            operations += Operation.CreateObject(OpId(1, ACTOR_A), null, parent, "page")

            // Three actors independently insert children, often choosing the same order key.
            val counters = mutableMapOf(ACTOR_A to 1L, ACTOR_B to 0L, ACTOR_C to 0L)
            val keys = listOf("3", "5", "7", "5V", "3V", "7V", "4", "6")
            repeat(60) {
                val actor = listOf(ACTOR_A, ACTOR_B, ACTOR_C).random(random)
                val lamport = counters.getValue(actor) + 1
                counters[actor] = lamport
                operations += Operation.CreateObject(
                    id = OpId(lamport, actor),
                    tx = null,
                    target = ObjectId(Base62.random(16, random)),
                    type = "stroke",
                    fields = mapOf(
                        StructuralFields.PARENT to FieldValue.Ref(parent),
                        StructuralFields.ORDER to FieldValue.Order(
                            FractionalIndex(keys.random(random)),
                        ),
                    ),
                )
            }

            val reference = DocumentState().also { it.applyAll(operations) }.children(parent)
            assertTrue(reference.isNotEmpty())

            repeat(5) { shuffleIndex ->
                val shuffled = operations.shuffled(Random(seed * 101 + shuffleIndex))
                val candidate = DocumentState().also { it.applyAll(shuffled) }.children(parent)
                assertEquals(
                    reference,
                    candidate,
                    "seed $seed permutation $shuffleIndex: child order diverged",
                )
            }
        }
    }

    /**
     * Applying a history twice - which is what happens every time a snapshot and a journal
     * overlap, or a sync peer resends - must be indistinguishable from applying it once.
     */
    @Test
    fun replayingTheWholeHistoryIsIdempotent() {
        val operations = randomHistory(Random(99), actorCount = 3, operationCount = 300)
        val state = DocumentState().also { it.applyAll(operations) }
        val hashOnce = state.contentHash()
        val exportOnce = state.export()

        state.applyAll(operations)
        state.applyAll(operations.shuffled(Random(5)))

        assertEquals(hashOnce, state.contentHash())
        assertEquals(exportOnce, state.export())
    }

    /** Two devices that each saw only part of the history converge once they exchange the rest. */
    @Test
    fun partialHistoriesConvergeAfterExchange() {
        val operations = randomHistory(Random(4242), actorCount = 3, operationCount = 250)
        val (firstHalf, secondHalf) = operations.withIndex()
            .partition { it.index % 2 == 0 }
            .let { (even, odd) -> even.map { it.value } to odd.map { it.value } }

        val deviceOne = DocumentState().also { it.applyAll(firstHalf) }
        val deviceTwo = DocumentState().also { it.applyAll(secondHalf) }
        assertTrue(
            deviceOne.contentHash() != deviceTwo.contentHash(),
            "the two halves should start out different, or this test proves nothing",
        )

        deviceOne.applyAll(secondHalf)
        deviceTwo.applyAll(firstHalf)

        assertEquals(deviceOne.contentHash(), deviceTwo.contentHash())
        assertEquals(deviceOne.export(), deviceTwo.export())
    }

    /**
     * Builds a plausible editing history: objects created and then repeatedly re-written, deleted
     * and restored, by several actors whose Lamport counters advance independently.
     */
    /** What sync sends has to do for a copy what the whole history would. */
    @Test
    fun whatIsBetweenTwoCopiesMakesThemTheSame() {
        repeat(60) { seed ->
            val random = Random(seed)
            val history = randomHistory(random, actorCount = 3, operationCount = 120)
            val whole = DocumentState().apply { applyAll(history) }
            val seen = VersionVector(listOf(ACTOR_A, ACTOR_B, ACTOR_C).associateWith { random.nextLong(0, 60) })
            val behind = DocumentState().apply { applyAll(history.filter { seen.covers(it.id) }) }
            val news = whole.operationsBetween(seen)
            assertTrue(news.none { seen.covers(it.id) })
            behind.applyAll(news.shuffled(random))
            assertEquals(whole.contentHash(), behind.contentHash(), "seed $seed")

            // In two parts, as a fold and what came after it.
            val middle = seen + VersionVector(mapOf(ACTOR_A to 70L, ACTOR_B to 55L))
            val parts = DocumentState().apply {
                applyAll(whole.operationsBetween(VersionVector.NOTHING, middle))
                applyAll(whole.operationsBetween(middle))
            }
            assertEquals(whole.contentHash(), parts.contentHash(), "seed $seed")
        }
    }

    private fun randomHistory(
        random: Random,
        actorCount: Int,
        operationCount: Int,
    ): List<Operation> {
        val actors = listOf(ACTOR_A, ACTOR_B, ACTOR_C).take(actorCount)
        val counters = actors.associateWith { 0L }.toMutableMap()
        val root = ObjectId("ROOT000000000000")
        val objects = mutableListOf(root)
        val operations = mutableListOf<Operation>()

        fun nextId(actor: ActorId): OpId {
            val lamport = counters.getValue(actor) + 1
            counters[actor] = lamport
            return OpId(lamport, actor)
        }

        operations += Operation.CreateObject(nextId(actors.first()), null, root, "note")

        repeat(operationCount) {
            val actor = actors.random(random)
            when (random.nextInt(10)) {
                0, 1, 2 -> {
                    val target = ObjectId(Base62.random(16, random))
                    objects += target
                    operations += Operation.CreateObject(
                        id = nextId(actor),
                        tx = null,
                        target = target,
                        type = listOf("page", "stroke", "textBox", "futureThing").random(random),
                        fields = mapOf(
                            StructuralFields.PARENT to FieldValue.Ref(objects.random(random)),
                            StructuralFields.ORDER to FieldValue.Order(
                                FractionalIndex(listOf("3", "5", "7", "5V").random(random)),
                            ),
                        ),
                    )
                }

                3, 4, 5, 6 -> operations += Operation.SetField(
                    id = nextId(actor),
                    tx = null,
                    target = objects.random(random),
                    field = listOf("title", "brush", "bounds", "colour").random(random),
                    value = when (random.nextInt(4)) {
                        0 -> FieldValue.Text("v${random.nextInt(1000)}")
                        1 -> FieldValue.Integer(random.nextLong(10_000))
                        2 -> FieldValue.Bool(random.nextBoolean())
                        else -> FieldValue.Decimal(random.nextDouble())
                    },
                )

                7 -> operations += Operation.SetField(
                    id = nextId(actor),
                    tx = null,
                    target = objects.random(random),
                    field = StructuralFields.DELETED,
                    value = FieldValue.Bool(random.nextBoolean()),
                )

                8 -> operations += Operation.SetField(
                    id = nextId(actor),
                    tx = null,
                    target = objects.random(random),
                    field = StructuralFields.PARENT,
                    value = FieldValue.Ref(objects.random(random)),
                )

                else -> operations += Operation.SetField(
                    id = nextId(actor),
                    tx = null,
                    target = objects.random(random),
                    field = StructuralFields.ORDER,
                    value = FieldValue.Order(
                        FractionalIndex(listOf("3", "4", "5", "6", "7").random(random)),
                    ),
                )
            }
        }
        return operations
    }
}
