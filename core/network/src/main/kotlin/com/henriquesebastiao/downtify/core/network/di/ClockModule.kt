package com.henriquesebastiao.downtify.core.network.di

import android.os.SystemClock
import com.henriquesebastiao.downtify.core.model.MonotonicClock
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Inject
import javax.inject.Singleton

/** The device's monotonic clock in ms (`elapsedRealtimeNanos`), for `clock_ping` / `clock_pong`. */
@Singleton
class AndroidMonotonicClock @Inject constructor() : MonotonicClock {
    override fun nowMs(): Double = SystemClock.elapsedRealtimeNanos() / NANOS_PER_MS

    private companion object {
        const val NANOS_PER_MS = 1_000_000.0
    }
}

@Module
@InstallIn(SingletonComponent::class)
internal abstract class ClockModule {
    @Binds
    abstract fun clock(clock: AndroidMonotonicClock): MonotonicClock
}
