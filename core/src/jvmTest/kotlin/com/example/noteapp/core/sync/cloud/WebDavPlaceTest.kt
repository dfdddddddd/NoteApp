package com.example.noteapp.core.sync.cloud

import com.example.noteapp.core.sync.ServerFault
import com.example.noteapp.core.sync.SyncProblem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WebDavPlaceTest {
    private fun faultOf(address: String, folder: String = "NoteApp") =
        assertFailsWith<SyncProblem.ServerNotReady>(address) { WebDavPlace.of(address, folder) }.fault

    @Test
    fun whatPeopleTypeIsUnderstood() {
        fun at(address: String, folder: String) = WebDavPlace.of(address, folder).folderAddress()
        assertEquals("https://nas.local:5006/home/NoteApp/", at(" nas.local:5006 ", "home/NoteApp"))
        assertEquals("https://nas.example.com/home/NoteApp/", at("https://nas.example.com/", "/home//NoteApp/"))
        assertEquals("https://cloud.example.com/remote.php/dav/files/me/My%20notes/", at("https://cloud.example.com/remote.php/dav/files/me/", "My notes"))
        assertEquals("http://192.168.1.20:5005/home/NoteApp/", at("http://192.168.1.20:5005", "home\\NoteApp"))
        assertEquals("https://nas.example.com/a/", at("davs://someone:secret@nas.example.com?x=1#y", "a"), "a password in an address is not kept")
        assertTrue(WebDavPlace.of("nas", "a").isEncrypted)
        assertFalse(WebDavPlace.of("http://nas", "a").isEncrypted)
        assertEquals("https://nas/a/", WebDavPlace.of("nas", "a/b").folderAddress(1))
    }

    @Test
    fun whatMakesNoSenseIsSaid() {
        for (address in listOf("", "   ", "my nas", "ftp://nas", "https://", "https:///x")) assertEquals(ServerFault.BAD_ADDRESS, faultOf(address), address)
        assertEquals(ServerFault.NO_FOLDER, faultOf("https://nas", " / "))
        assertEquals(ServerFault.NO_FOLDER, faultOf("https://nas", "home/../other"))
    }

    @Test
    fun withoutEncryptionOnlyAtHome() {
        for (host in listOf("10.0.0.2", "192.168.1.2", "172.16.0.1", "172.31.9.9", "169.254.1.1", "127.0.0.1", "100.64.1.1", "nas", "NAS.local", "nas.lan", "nas.home.arpa", "[fd00::1]", "[fe80::1]", "[::1]"))
            assertTrue(WebDavPlace.isAtHome(host), host)
        for (host in listOf("8.8.8.8", "172.32.0.1", "192.169.1.1", "100.128.0.1", "nas.example.com", "local.example.com", "192.168.1.2.example.com", "[2001:db8::1]", "3232235777", "0x7f000001", ""))
            assertFalse(WebDavPlace.isAtHome(host), host)
        assertEquals(ServerFault.NOT_PRIVATE, faultOf("http://nas.example.com:5005"))
    }
}
