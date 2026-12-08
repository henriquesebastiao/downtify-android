package com.henriquesebastiao.downtify.feature.radio

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.henriquesebastiao.downtify.core.data.radio.RadioRepository
import com.henriquesebastiao.downtify.core.player.PlayerController
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import retrofit2.HttpException

enum class RadioProblem { Unavailable, Permission, Network }
data class RadioUiState(val connecting: Boolean = false, val problem: RadioProblem? = null)

@HiltViewModel
class RadioViewModel @Inject constructor(
    private val repository: RadioRepository,
    private val player: PlayerController,
) : ViewModel() {
    private val mutable = MutableStateFlow(RadioUiState())
    val state = mutable.asStateFlow()
    val playback = player.state

    fun listen() {
        if (mutable.value.connecting) return
        mutable.value = RadioUiState(connecting = true)
        viewModelScope.launch {
            try {
                val code = player.startRadio()
                mutable.value = RadioUiState(
                    problem = when (code) {
                        0 -> null
                        androidx.media3.session.SessionError.ERROR_PERMISSION_DENIED -> RadioProblem.Permission
                        else -> RadioProblem.Network
                    },
                )
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: IOException) {
                mutable.value = RadioUiState(problem = RadioProblem.Network)
            }
        }
    }
    fun stop() {
        player.stopRadio()
    }
    fun refresh() {
        viewModelScope.launch {
            try {
                repository.status()
                mutable.update { it.copy(problem = null) }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: HttpException) {
                mutable.update {
                    it.copy(
                        problem = when (error.code()) {
                            403 -> RadioProblem.Permission
                            404 -> RadioProblem.Unavailable
                            else -> RadioProblem.Network
                        },
                    )
                }
            } catch (_: IOException) {
                mutable.update { it.copy(problem = RadioProblem.Network) }
            }
        }
    }
}
