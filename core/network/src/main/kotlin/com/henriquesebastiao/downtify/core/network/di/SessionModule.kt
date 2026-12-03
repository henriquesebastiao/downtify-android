package com.henriquesebastiao.downtify.core.network.di

import com.henriquesebastiao.downtify.core.network.session.WebSessionSource
import com.henriquesebastiao.downtify.core.network.session.WebSessionStore
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/** Lets callers depend on [WebSessionSource] and tests substitute a fake. */
@Module
@InstallIn(SingletonComponent::class)
abstract class SessionModule {

    @Binds
    abstract fun webSessionSource(store: WebSessionStore): WebSessionSource
}
