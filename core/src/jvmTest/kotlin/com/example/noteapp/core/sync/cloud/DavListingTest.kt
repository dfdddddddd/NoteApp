package com.example.noteapp.core.sync.cloud

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class DavListingTest {
    /** Shapes as Apache, nginx and IIS answer: other prefixes, none at all, full addresses, escapes. */
    @Test
    fun answersOfDifferentServersAreRead() {
        val apache = """<?xml version="1.0" encoding="utf-8"?>
            <D:multistatus xmlns:D="DAV:" xmlns:ns0="DAV:">
            <D:response xmlns:lp1="DAV:" xmlns:g0="DAV:"><D:href>/home/Note%20App/</D:href>
            <D:propstat><D:prop><lp1:resourcetype><D:collection/></lp1:resourcetype><lp1:getlastmodified>Tue, 29 Dec 2026 10:00:00 GMT</lp1:getlastmodified><lp1:getetag>"1000-abc"</lp1:getetag></D:prop><D:status>HTTP/1.1 200 OK</D:status></D:propstat>
            <D:propstat><D:prop><g0:getcontentlength/></D:prop><D:status>HTTP/1.1 404 Not Found</D:status></D:propstat></D:response>
            <D:response><D:href>/home/Note%20App/n%7Eabc%C3%A9.seg</D:href>
            <D:propstat><D:prop><lp1:resourcetype/><lp1:getcontentlength>42</lp1:getcontentlength></D:prop><D:status>HTTP/1.1 200 OK</D:status></D:propstat></D:response>
            </D:multistatus>"""
        assertEquals(
            listOf(DavEntry("Note App", true, null, "\"1000-abc\"", "Tue, 29 Dec 2026 10:00:00 GMT"), DavEntry("n~abcé.seg", false, 42, null, null)),
            DavListing.read(apache),
        )
        val plain = "<multistatus xmlns='DAV:' note='a > b'><!-- <response> --><response><href>http://nas/x/a&amp;b&#x41;</href><propstat><status>HTTP/1.1 200 OK</status>" +
            "<prop><getcontentlength><![CDATA[7]]></getcontentlength></prop></propstat></response></multistatus>\n"
        assertEquals(listOf(DavEntry("a&bA", false, 7, null, null)), DavListing.read(plain))
    }

    @Test
    fun aListThatIsCutShortIsNotAShorterList() {
        val whole = "<a:multistatus xmlns:a=\"DAV:\"><a:response><a:href>/f/one</a:href></a:response><a:response><a:href>/f/two</a:href></a:response></a:multistatus>"
        assertEquals(2, DavListing.read(whole).size)
        for (length in 0 until whole.length) assertFailsWith<DavListing.NotOne>("$length") { DavListing.read(whole.take(length)) }
    }

    @Test
    fun aWebPageIsNotAList() {
        for (page in listOf("<!DOCTYPE html><html><body>Sign in</body></html>", "<html><p>Hi</html>", "<html></html>", "hello", ""))
            assertFailsWith<DavListing.NotOne> { DavListing.read(page) }
    }
}
