package com.henriquesebastiao.downtify.core.player.sync

import com.henriquesebastiao.downtify.core.data.devices.DevicesRepository
import com.henriquesebastiao.downtify.core.data.di.ApplicationScope
import com.henriquesebastiao.downtify.core.model.QueueRef
import com.henriquesebastiao.downtify.core.model.RemoteAction
import com.henriquesebastiao.downtify.core.model.SyncRole
import com.henriquesebastiao.downtify.core.model.sync.SyncMath
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

/** This device's role in the group, from the repository's group and own id. */
@Singleton
internal class SyncGateImpl @Inject constructor(
    private val devices: DevicesRepository,
    @ApplicationScope scope: CoroutineScope,
) : SyncGate {
    override val role: StateFlow<SyncRole> =
        combine(devices.group, devices.selfId) { group, self -> SyncMath.roleIn(group, self) }
            .stateIn(scope, SharingStarted.Eagerly, SyncRole.None)

    // Read from the repository itself, so it is never a step behind a group change.
    override val inGroup: Boolean
        get() = SyncMath.roleIn(devices.group.value, devices.selfId.value) != SyncRole.None

    override suspend fun relayToLeader(action: RemoteAction, positionSeconds: Double?, queue: QueueRef?): Boolean {
        val group = devices.group.value ?: return false
        if (SyncMath.roleIn(group, devices.selfId.value) != SyncRole.Follower) return false
        return devices.command(group.leader.id, action, positionSeconds, queue)
    }
}
