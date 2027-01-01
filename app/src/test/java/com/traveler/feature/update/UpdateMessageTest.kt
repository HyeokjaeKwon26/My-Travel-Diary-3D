package com.traveler.feature.update

import org.junit.Test
import org.junit.Assert.*

class UpdateMessageTest {
    @Test fun networkFailureHasActionAndNoDiagnosticDetails() {
        val message = updateMessage(java.net.UnknownHostException("Unable to resolve host example.invalid"), "오류")
        assertTrue(message.contains("인터넷 연결"))
        assertFalse(message.contains("example.invalid"))
        assertTrue(updateMessage(java.net.SocketTimeoutException(), "오류").contains("잠시 후"))
        assertTrue(updateMessage(javax.net.ssl.SSLException("internal"), "오류").contains("안전한 연결"))
    }

    @Test fun keepFriendlyValidationButHideFileAndNetworkDetails() {
        assertEquals("다시 확인", updateMessage(IllegalStateException("다시 확인"), "오류"))
        assertEquals("오류", updateMessage(java.io.IOException("/data/app"), "오류"))
        assertEquals("오류", updateMessage(IllegalArgumentException("파일 /data/user/0"), "오류"))
    }
}
