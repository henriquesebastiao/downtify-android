package com.henriquesebastiao.downtify.core.player.sync

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
internal abstract class SyncBindings {
    @Binds
    abstract fun gate(gate: SyncGateImpl): SyncGate

    @Binds
    abstract fun host(host: RemoteControlHostImpl): RemoteControlHost

    @Binds
    abstract fun engine(engine: SyncEngineImpl): SyncEngine
}
