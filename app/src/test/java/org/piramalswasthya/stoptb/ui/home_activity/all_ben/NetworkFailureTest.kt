package org.piramalswasthya.stoptb.ui.home_activity.all_ben

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class NetworkFailureTest {

    @Test
    fun platformNetworkExceptionsAreNetworkFailures() {
        assertThat(isNetworkFailure("Unable to resolve host \"hub.local\": No address associated with hostname")).isTrue()
        assertThat(isNetworkFailure("failed to connect to /192.168.1.10 (port 8080)")).isTrue()
        assertThat(isNetworkFailure("timeout")).isTrue()
        assertThat(isNetworkFailure("Read timed out")).isTrue()
        assertThat(isNetworkFailure("connect failed: ENETUNREACH (Network is unreachable)")).isTrue()
    }

    @Test
    fun serverAndAppMessagesAreNotNetworkFailures() {
        assertThat(isNetworkFailure("HTTP Error 500")).isFalse()
        assertThat(isNetworkFailure("Camp Hub not connected")).isFalse()
        assertThat(isNetworkFailure("Beneficiary not found")).isFalse()
    }
}
