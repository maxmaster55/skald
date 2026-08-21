/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.mascot

import org.junit.Assert.assertEquals
import org.junit.Test

class MascotStatusControllerTest {

    @Test
    fun operationLifecyclePublishesSemanticStates() {
        val controller = MascotStatusController()

        val token = controller.begin(MascotOperation.ANALYSIS)
        assertEquals(MascotStatusState(MascotStatus.WORKING, MascotOperation.ANALYSIS), controller.state.value)

        controller.success(token)
        assertEquals(MascotStatusState(MascotStatus.SUCCESS, MascotOperation.ANALYSIS), controller.state.value)
    }

    @Test
    fun errorsWinWhileOtherWorkRemainsTracked() {
        val controller = MascotStatusController()
        val chat = controller.begin(MascotOperation.CHAT)
        val download = controller.begin(MascotOperation.MODEL_DOWNLOAD)

        controller.error(chat)
        assertEquals(MascotStatusState(MascotStatus.ERROR, MascotOperation.CHAT), controller.state.value)

        controller.cancel(chat)
        assertEquals(MascotStatusState(MascotStatus.WORKING, MascotOperation.MODEL_DOWNLOAD), controller.state.value)

        controller.cancel(download)
        assertEquals(MascotStatusState(), controller.state.value)
    }

    @Test
    fun unknownOrRepeatedCompletionCannotCorruptAnotherOperation() {
        val controller = MascotStatusController()
        val token = controller.begin(MascotOperation.HARDWARE_TEST)

        controller.success(Long.MAX_VALUE)
        controller.cancel(Long.MAX_VALUE)
        assertEquals(MascotOperation.HARDWARE_TEST, controller.state.value.operation)

        controller.cancel(token)
        controller.error(token)
        assertEquals(MascotStatusState(), controller.state.value)
    }
}
