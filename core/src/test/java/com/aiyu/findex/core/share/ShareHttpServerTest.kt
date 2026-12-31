package com.aiyu.findex.core.share

import fi.iki.elonen.NanoHTTPD.Response
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ShareHttpServerTest {

    @Test
    fun `negative Content-Length is rejected with HTTP 400 for both JSON bodies and uploads`() {
        for (raw in listOf("-1", "-1024", "-999999999999")) {
            val uploadErr = assertThrows(ShareHttpServer.ApiException::class.java) {
                ShareHttpServer.parseContentLength(raw, required = true)
            }
            assertEquals(Response.Status.BAD_REQUEST, uploadErr.status)
            assertEquals("length", uploadErr.code)

            val bodyErr = assertThrows(ShareHttpServer.ApiException::class.java) {
                ShareHttpServer.parseContentLength(raw, required = false, maxBytes = ShareHttpServer.MAX_JSON.toLong())
            }
            assertEquals(Response.Status.BAD_REQUEST, bodyErr.status)
            assertEquals("length", bodyErr.code)
        }
    }

    @Test
    fun `malformed Content-Length is rejected with HTTP 400`() {
        for (raw in listOf("", "   ", "abc", "12.5")) {
            val err = assertThrows(ShareHttpServer.ApiException::class.java) {
                ShareHttpServer.parseContentLength(raw, required = true)
            }
            assertEquals(Response.Status.BAD_REQUEST, err.status)
        }
    }

    @Test
    fun `missing Content-Length requires 411 for upload and defaults to zero for JSON body`() {
        val uploadErr = assertThrows(ShareHttpServer.ApiException::class.java) {
            ShareHttpServer.parseContentLength(null, required = true)
        }
        assertEquals(Response.Status.LENGTH_REQUIRED, uploadErr.status)
        assertEquals(0L, ShareHttpServer.parseContentLength(null, required = false, maxBytes = ShareHttpServer.MAX_JSON.toLong()))
    }

    @Test
    fun `valid and oversized Content-Length values are handled accurately`() {
        assertEquals(0L, ShareHttpServer.parseContentLength("0", required = true))
        assertEquals(42L, ShareHttpServer.parseContentLength(" 42 ", required = false, maxBytes = ShareHttpServer.MAX_JSON.toLong()))

        val tooLarge = assertThrows(ShareHttpServer.ApiException::class.java) {
            ShareHttpServer.parseContentLength((ShareHttpServer.MAX_JSON + 1L).toString(), required = false, maxBytes = ShareHttpServer.MAX_JSON.toLong())
        }
        assertEquals(Response.Status.PAYLOAD_TOO_LARGE, tooLarge.status)
    }
}
