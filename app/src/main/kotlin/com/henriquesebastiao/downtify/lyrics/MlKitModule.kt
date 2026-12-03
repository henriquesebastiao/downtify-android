package com.henriquesebastiao.downtify.lyrics

import com.henriquesebastiao.downtify.core.data.lyrics.LyricsTranslator
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
internal abstract class MlKitModule {
    @Binds
    abstract fun lyricsTranslator(impl: MlKitLyricsTranslator): LyricsTranslator
}
