package com.henriquesebastiao.downtify.core.data.devices

import com.henriquesebastiao.downtify.core.model.LeadResult
import com.henriquesebastiao.downtify.core.model.PlaybackLiveEvent
import com.henriquesebastiao.downtify.core.model.PlaybackSession
import com.henriquesebastiao.downtify.core.model.PresenceDevice
import com.henriquesebastiao.downtify.core.model.QueueRef
import com.henriquesebastiao.downtify.core.model.RemoteAction
import com.henriquesebastiao.downtify.core.model.SyncedSong
import com.henriquesebastiao.downtify.core.network.NetworkJson
import com.henriquesebastiao.downtify.core.network.PlaybackSyncApi
import com.henriquesebastiao.downtify.core.network.dto.CommandRequest
import com.henriquesebastiao.downtify.core.network.dto.PlaybackSessionDto
import com.henriquesebastiao.downtify.core.network.dto.SyncLeadRequest
import com.henriquesebastiao.downtify.core.network.dto.SyncLeaveRequest
import com.henriquesebastiao.downtify.core.network.dto.SyncOutputRequest
import com.henriquesebastiao.downtify.core.network.dto.SyncStartRequest
import com.henriquesebastiao.downtify.core.network.dto.TransferRequest
import java.io.IOException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Response

@OptIn(ExperimentalCoroutinesApi::class)
class DevicesRepositoryTest {
    private class FakeApi : PlaybackSyncApi {
        var sessions: Response<List<PlaybackSessionDto>> = Response.success(emptyList())
        var sync: Response<JsonElement> = Response.success(JsonNull)
        var lead: Response<JsonElement> = Response.success(JsonNull)
        var failWith: IOException? = null
        val calls = mutableListOf<String>()
        var lastCommand: CommandRequest? = null
        var lastOutput: SyncOutputRequest? = null

        private fun <T> maybeFail(name: String, value: T): T {
            calls += name
            failWith?.let { throw it }
            return value
        }

        override suspend fun sessions(player: String) = maybeFail("sessions:$player", sessions)
        override suspend fun transfer(body: TransferRequest) = maybeFail("transfer:${body.id}", Response.success(Unit))
        override suspend fun command(body: CommandRequest): Response<Unit> {
            lastCommand = body
            return maybeFail("command", Response.success(Unit))
        }
        override suspend fun getSync() = maybeFail("getSync", sync)
        override suspend fun postSync(body: SyncStartRequest) = maybeFail("postSync", sync)
        override suspend fun leave(body: SyncLeaveRequest) = maybeFail("leave", sync)
        override suspend fun lead(body: SyncLeadRequest) = maybeFail("lead:${body.take}:${body.claim}", lead)
        override suspend fun output(body: SyncOutputRequest): Response<JsonElement> {
            lastOutput = body
            return maybeFail("output", sync)
        }
        override suspend fun deleteSync() = maybeFail("deleteSync", Response.success(Unit))
    }

    private fun error(code: Int) =
        Response.error<JsonElement>(code, "".toResponseBody("application/json".toMediaType()))

    private fun group(json: String): JsonElement = NetworkJson.parseToJsonElement(json)

    private fun lastFrame() = NetworkJson.parseToJsonElement(sent.last()).jsonObject

    private val api = FakeApi()
    private val sent = mutableListOf<String>()
    private var socketOpen = true
    private val volume = MutableStateFlow(0.5f)
    private val syncAuto = MutableStateFlow(true)

    private fun TestScope.repository(paired: Boolean = true) = DevicesRepositoryImpl(
        apiProvider = { api.takeIf { paired } },
        sendFrame = { frame -> socketOpen.also { if (it) sent += frame } },
        clientIdProvider = { "me" },
        volume = volume,
        syncAuto = syncAuto,
        scope = backgroundScope,
        presenceIntervalMs = 30_000,
    ).also { runCurrent() }

    private fun song(id: String) = SyncedSong(id, "f/$id.mp3", id, "", "", 0.0)

    private fun session(id: String, player: String, queued: Boolean = false) = PlaybackSession(
        id, player, "Device", song("t"), paused = false, positionSeconds = 1.0, volume = null,
        queue = if (queued) QueueRef(listOf(song("t")), 0) else null,
        current = false,
    )

    @Test
    fun `sessions merge the GET with playback_state frames and stopped removes`() = runTest(StandardTestDispatcher()) {
        api.sessions = Response.success(
            listOf(
                PlaybackSessionDto(id = "d:a", player = "a", client = "A", paused = true, position = 5.0),
                PlaybackSessionDto(id = "d:me", player = "me", client = "Me", current = true),
            ),
        )
        val repo = repository()
        repo.refresh()
        assertEquals(listOf("d:a", "d:me"), repo.sessions.value.map { it.id })
        assertTrue(api.calls.contains("sessions:me"))

        // The frame has no queue: the one we knew is kept.
        repo.dispatch(PlaybackLiveEvent.SessionUpdated(session("d:a", "a", queued = true)))
        repo.dispatch(PlaybackLiveEvent.SessionUpdated(session("d:a", "a").copy(positionSeconds = 9.0)))
        val a = repo.sessions.value.first { it.id == "d:a" }
        assertEquals(9.0, a.positionSeconds, 0.0)
        assertEquals(1, a.queue!!.items.size)

        repo.dispatch(PlaybackLiveEvent.SessionUpdated(session("d:new", "n")))
        assertEquals("d:new", repo.sessions.value.first().id)
        repo.dispatch(PlaybackLiveEvent.SessionStopped("d:a"))
        assertEquals(listOf("d:new", "d:me"), repo.sessions.value.map { it.id })
    }

    @Test
    fun `selfId is the presence entry whose player is our client id`() = runTest(StandardTestDispatcher()) {
        val repo = repository()
        repo.dispatch(
            PlaybackLiveEvent.Presence(
                listOf(
                    PresenceDevice("dev:other", "other", true, "PC", null),
                    PresenceDevice("dev:me", "me", true, "Phone", 0.5f),
                ),
            ),
        )
        assertEquals("dev:me", repo.selfId.value)
        assertEquals(2, repo.present.value.size)
        repo.dispatch(PlaybackLiveEvent.Presence(emptyList()))
        assertNull(repo.selfId.value)
    }

    @Test
    fun `playback_sync sets the group and every frame reaches liveEvents`() = runTest(StandardTestDispatcher()) {
        val repo = repository()
        val seen = mutableListOf<PlaybackLiveEvent>()
        backgroundScope.launch { repo.liveEvents.collect { seen += it } }
        runCurrent()
        val group = com.henriquesebastiao.downtify.core.model.SyncGroup(
            "g",
            com.henriquesebastiao.downtify.core.model.SyncMember("a", "pa"),
            listOf(com.henriquesebastiao.downtify.core.model.SyncMember("a", "pa")),
        )
        val event = PlaybackLiveEvent.Sync(group, null)
        repo.dispatch(event)
        runCurrent()
        assertEquals(group, repo.group.value)
        assertEquals(listOf<PlaybackLiveEvent>(event), seen)
        repo.dispatch(PlaybackLiveEvent.Sync(null, null))
        assertNull(repo.group.value)
    }

    @Test
    fun `lead maps 409 to Refused, a 200 to Granted and anything else to Failed`() = runTest(StandardTestDispatcher()) {
        val repo = repository()
        api.lead = error(409)
        assertEquals(LeadResult.Refused, repo.lead("d:b"))
        api.lead = error(404)
        assertEquals(LeadResult.Failed, repo.lead("d:b"))
        api.lead = Response.success(
            group("""{"id":"g","leader":{"id":"d:b","player":"pb"},"members":[{"id":"d:b","player":"pb"}]}"""),
        )
        assertEquals(LeadResult.Granted, repo.lead("d:b", take = true))
        assertEquals("d:b", repo.group.value!!.leader.id)
        assertTrue(api.calls.contains("lead:true:null"))
        api.failWith = IOException("offline")
        assertEquals(LeadResult.Failed, repo.lead("d:b"))
    }

    @Test
    fun `a 404 or a network error is silent and keeps the state`() = runTest(StandardTestDispatcher()) {
        val repo = repository()
        api.sessions = Response.error(404, "".toResponseBody("application/json".toMediaType()))
        api.sync = error(404)
        repo.refresh()
        assertTrue(repo.sessions.value.isEmpty())
        assertNull(repo.group.value)
        api.failWith = IOException("offline")
        repo.refresh()
        assertFalse(repo.transfer("d:a"))
        assertFalse(repo.command("d:a", RemoteAction.Pause))
        assertFalse(repo.startSync("a", listOf("b")))
        assertFalse(repo.endSync())
        assertFalse(repo.setOutput(null))
    }

    @Test
    fun `an unpaired repository does nothing`() = runTest(StandardTestDispatcher()) {
        val repo = repository(paired = false)
        repo.refresh()
        assertFalse(repo.transfer("x"))
        assertEquals(LeadResult.Failed, repo.lead("x"))
        assertTrue(api.calls.isEmpty())
    }

    @Test
    fun `command, group REST calls and output build the right requests`() = runTest(StandardTestDispatcher()) {
        val repo = repository()
        assertTrue(repo.command("d:a", RemoteAction.Seek, positionSeconds = 12.0))
        assertEquals("seek", api.lastCommand!!.action)
        assertEquals(12.0, api.lastCommand!!.position!!, 0.0)
        assertTrue(repo.command("d:a", RemoteAction.Volume, level = 0.3f))
        assertEquals("volume", api.lastCommand!!.action)

        api.sync = Response.success(
            group(
                """{"id":"g","leader":{"id":"a","player":"pa"},""" +
                    """"members":[{"id":"a","player":"pa","output":false}]}""",
            ),
        )
        assertTrue(repo.startSync("a", listOf("b")))
        assertFalse(repo.group.value!!.members.single().output)
        assertTrue(repo.setOutput(listOf("a", "b")))
        val listed = api.lastOutput!!.ids as kotlinx.serialization.json.JsonArray
        assertEquals("a", listed[0].jsonPrimitive.content)
        assertTrue(repo.setOutput(null))
        assertEquals("all", api.lastOutput!!.ids.jsonPrimitive.content)
        api.sync = Response.success(JsonNull)
        assertTrue(repo.leave("a"))
        assertNull(repo.group.value)
    }

    @Test
    fun `presence goes out on open, every 30 seconds and on a change`() = runTest(StandardTestDispatcher()) {
        val repo = repository()
        assertTrue(sent.isEmpty())
        repo.onSocketOpened()
        runCurrent()
        assertEquals(1, sent.size)
        val first = NetworkJson.parseToJsonElement(sent[0]).jsonObject
        assertEquals("presence", first["type"]!!.jsonPrimitive.content)
        assertEquals("0.5", first["volume"]!!.jsonPrimitive.content)

        advanceTimeBy(30_001)
        assertEquals(2, sent.size)
        advanceTimeBy(30_000)
        assertEquals(3, sent.size)

        syncAuto.value = false
        runCurrent()
        assertEquals(4, sent.size)
        assertEquals("false", lastFrame()["auto_sync"]!!.jsonPrimitive.content)
        volume.value = 0.9f
        advanceTimeBy(300)
        assertEquals(5, sent.size)
        assertEquals("0.9", lastFrame()["volume"]!!.jsonPrimitive.content)

        // The socket closes: the loop ends at its next beat, nothing more is sent.
        socketOpen = false
        advanceTimeBy(30_001)
        val count = sent.size
        socketOpen = true
        advanceTimeBy(90_000)
        assertEquals(count, sent.size)
    }

    @Test
    fun `leader state and clock ping are sent as frames`() = runTest(StandardTestDispatcher()) {
        val repo = repository()
        assertTrue(repo.sendClockPing(5.0))
        assertEquals(
            "clock_ping",
            NetworkJson.parseToJsonElement(sent.single()).jsonObject["type"]!!
                .jsonPrimitive.content,
        )
        socketOpen = false
        assertFalse(repo.sendClockPing(6.0))
    }
}
