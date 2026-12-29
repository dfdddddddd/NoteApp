package com.example.noteapp.core.live

import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.platform.JavaCrypto
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class KnownDeviceTest {
    @Test
    fun aShortCodeHoldsTheAddressOfAnyNetworkAtHome() {
        for ((server, length) in listOf("192.168.1.20" to 12, "192.168.255.255" to 12, "172.16.0.1" to 13, "172.31.9.8" to 13, "10.0.0.138" to 14, "100.64.3.4" to 15, "127.0.0.1" to 15, "192.168.43.1:54321" to 15, "10.1.2.3:1" to 17)) {
            val code = assertNotNull(ShortCode.new(server, JavaCrypto), server)
            assertEquals(length, code.letters.length, server)
            for (typed in listOf(code.letters, code.text(), code.text().lowercase().replace(' ', '-'), " ${code.text()} ")) {
                val read = assertNotNull(ShortCode.read(typed), "$server as $typed")
                assertEquals(server, read.server)
                assertEquals(code.letters, read.letters)
            }
        }
        for (server in listOf("notes.example.org", "[fe80::1]", "300.1.1.1", "wss://192.168.1.2", "192.168.1.2:70000")) assertNull(ShortCode.new(server, JavaCrypto), server)
    }

    @Test
    fun anythingElseIsNoShortCode() {
        val code = assertNotNull(ShortCode.new("192.168.1.20", JavaCrypto)).letters
        for (text in listOf("", "abcdefgh", code.dropLast(1), code + "a", "Kinematics", code.replaceRange(5, 6, "0"), LiveInvite.new("192.168.1.20", NoteId("note1234"), JavaCrypto).text())) assertNull(ShortCode.read(text), text)
    }

    @Test
    fun aWrongLetterLeadsSomewhereElse() {
        val code = assertNotNull(ShortCode.new("192.168.1.20", JavaCrypto))
        val last = if (code.letters.last() == 'a') 'b' else 'a'
        val wrong = assertNotNull(ShortCode.read(code.letters.dropLast(1) + last))
        assertEquals(code.server, wrong.server)
        assertNotEquals(code.key(JavaCrypto).room, wrong.key(JavaCrypto).room)
        assertEquals(code.key(JavaCrypto).room, assertNotNull(ShortCode.read(code.text())).key(JavaCrypto).room)
    }

    @Test
    fun oneCodeInvitesAndPairs() {
        val invite = LiveInvite.new("192.168.1.20:9", NoteId("note1234"), JavaCrypto)
        val link = PairLink("192.168.1.20:9", MeetingKey.newSecret(JavaCrypto))
        val both = link.after(invite)
        assertEquals(invite, LiveInvite.parse("Scan: $both"))
        assertEquals(link, PairLink.parse("Scan: $both"))
        assertEquals(link, PairLink.parse(link.text()))
        assertNull(LiveInvite.parse(link.text()))
        assertNull(PairLink.parse(invite.text()))
        val secure = PairLink("wss://notes.example.org", link.secret)
        assertEquals(secure, PairLink.parse(secure.text()))
    }

    @Test
    fun onlyThoseWhoKnowADeviceRecogniseIt() {
        val ben = KnownDevice("1", "Ben", MeetingKey.newSecret(JavaCrypto))
        val eva = KnownDevice("2", "Eva", MeetingKey.newSecret(JavaCrypto))
        val beacon = Beacon.of(listOf(ben), JavaCrypto)
        assertTrue(beacon.isFor(ben, JavaCrypto))
        assertFalse(beacon.isFor(eva, JavaCrypto))
        assertNotEquals(beacon.marks, Beacon.of(listOf(ben), JavaCrypto).marks)
        assertTrue(Beacon.of(List(100) { ben.copy(secret = "$it") }, JavaCrypto).marks.joinToString(",").length < 250)
    }
}
