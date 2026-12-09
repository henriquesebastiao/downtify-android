package com.henriquesebastiao.downtify.core.player.sync

import com.henriquesebastiao.downtify.core.model.RemoteAction
import com.henriquesebastiao.downtify.core.model.SyncRole
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncGateTest {
    @Test
    fun `role and inGroup follow the group and the own id`() = runTest {
        val devices = FakeDevices()
        val gate = SyncGateImpl(devices, backgroundScope)
        assertEquals(SyncRole.None, gate.role.value)
        assertFalse(gate.inGroup)
        devices.group.value = group("a", "a", "me")
        assertTrue(gate.inGroup)
        devices.group.value = group("me", "me", "a")
        assertTrue(gate.inGroup)
        devices.selfId.value = "stranger"
        assertFalse(gate.inGroup)
    }

    @Test
    fun `a follower relays to the leader, others run locally`() = runTest {
        val devices = FakeDevices()
        val gate = SyncGateImpl(devices, backgroundScope)
        assertFalse(gate.relayToLeader(RemoteAction.Pause))
        devices.group.value = group("me", "me", "a")
        assertFalse(gate.relayToLeader(RemoteAction.Pause))
        assertTrue(devices.commands.isEmpty())
        devices.group.value = group("a", "a", "me")
        assertTrue(gate.relayToLeader(RemoteAction.Seek, positionSeconds = 12.0))
        assertEquals(Command("a", RemoteAction.Seek, 12.0, null), devices.commands.single())
    }
}
