package com.henriquesebastiao.downtify.core.network

import com.henriquesebastiao.downtify.core.model.HandoverReason
import com.henriquesebastiao.downtify.core.model.PlaybackLiveEvent
import com.henriquesebastiao.downtify.core.model.RemoteAction
import com.henriquesebastiao.downtify.core.model.SyncState
import com.henriquesebastiao.downtify.core.model.SyncedSong
import com.henriquesebastiao.downtify.core.network.live.LiveEvent
import com.henriquesebastiao.downtify.core.network.live.LiveUpdatesClient
import com.henriquesebastiao.downtify.core.network.live.PlaybackFrames
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Every playback frame of `WS /api/ws`, as the server sends it, and the ones the app sends. */
class PlaybackFramesTest {
    private fun playback(text: String, receivedMs: Double = 0.0): PlaybackLiveEvent =
        (LiveUpdatesClient.parse(text, receivedMs) as LiveEvent.Playback).event

    private val song = """{ "title": "Roads", "artist": "Portishead", "album": "Dummy", "duration": 305, """ +
        """"file": "a/b.mp3", "track_id": "t1" }"""

    @Test
    fun `playback_transferred names the player that pauses`() {
        val event = playback(
            """{"type":"playback_transferred","id":"dev:p1","player":"p1","to":"Firefox on Linux"}""",
        ) as PlaybackLiveEvent.Transferred
        assertEquals("dev:p1", event.sessionId)
        assertEquals("p1", event.player)
        assertEquals("Firefox on Linux", event.to)
    }

    @Test
    fun `playback_command carries the load queue and position`() {
        val event = playback(
            """{"type":"playback_command","id":"dev:p1","player":"p1","action":"load","from":"Pixel",""" +
                """"position":42.5,"queue":{"items":[$song],"index":0}}""",
        ) as PlaybackLiveEvent.Command
        assertEquals(RemoteAction.Load, event.command.action)
        assertEquals("Pixel", event.command.from)
        assertEquals(42.5, event.command.positionSeconds!!, 0.0)
        val first = event.command.queue!!.items.single()
        assertEquals("t1", first.trackId)
        assertEquals("a/b.mp3", first.file)
        assertEquals(305.0, first.durationSeconds, 0.0)
        assertNull(event.command.level)
    }

    @Test
    fun `playback_command volume has a level and an unknown action is dropped`() {
        val volume = playback(
            """{"type":"playback_command","id":"d:p","player":"p","action":"volume","from":"x","level":0.25}""",
        ) as PlaybackLiveEvent.Command
        assertEquals(RemoteAction.Volume, volume.command.action)
        assertEquals(0.25f, volume.command.level!!, 0f)
        assertNull(LiveUpdatesClient.parse("""{"type":"playback_command","id":"d:p","player":"p","action":"dance"}"""))
    }

    @Test
    fun `playback_state with a session updates it and has no queue`() {
        val event = playback(
            """{"type":"playback_state","session":{"id":"dev:p1","player":"p1","client":"Pixel 8",""" +
                """"track":{"title":"Roads","file":"a.mp3"},"paused":false,"position":54.2,""" +
                """"started_at":"2026-09-27T19:10:03+00:00","seconds_ago":0,"volume":0.8}}""",
        ) as PlaybackLiveEvent.SessionUpdated
        assertEquals("dev:p1", event.session.id)
        assertEquals("Pixel 8", event.session.client)
        assertEquals(54.2, event.session.positionSeconds, 0.0)
        assertEquals(0.8f, event.session.volume!!, 0f)
        assertNull(event.session.queue)
        assertEquals("", event.session.track.artist)
    }

    @Test
    fun `playback_state stopped removes the session`() {
        val event = playback("""{"type":"playback_state","id":"dev:p1","stopped":true}""")
        assertEquals(PlaybackLiveEvent.SessionStopped("dev:p1"), event)
    }

    @Test
    fun `presence lists the devices and tolerates a missing volume`() {
        val event = playback(
            """{"type":"presence","devices":[{"id":"dev:p1","player":"p1","auto_sync":true,""" +
                """"label":"PC","volume":0.85},""" +
                """{"id":"dev2:p2","player":"p2","auto_sync":false,"label":""}]}""",
        ) as PlaybackLiveEvent.Presence
        assertEquals(2, event.devices.size)
        assertEquals(0.85f, event.devices[0].volume!!, 0f)
        assertFalse(event.devices[1].autoSync)
        assertNull(event.devices[1].volume)
    }

    @Test
    fun `playback_sync without handover and with a null group`() {
        val none = playback("""{"type":"playback_sync","group":null}""") as PlaybackLiveEvent.Sync
        assertNull(none.group)
        assertNull(none.handover)
        val group = playback(
            """{"type":"playback_sync","group":{"id":"k3","leader":{"id":"a","player":"pa","output":true},""" +
                """"members":[{"id":"a","player":"pa"},{"id":"b","player":"pb","output":false}]}}""",
        ) as PlaybackLiveEvent.Sync
        assertEquals("k3", group.group!!.id)
        assertNull(group.handover)
        // `output` absent means it sounds.
        assertTrue(group.group!!.members[0].output)
        assertFalse(group.group!!.members[1].output)
    }

    @Test
    fun `playback_sync handover carries the queue and the last state, or null`() {
        val frame = """{"type":"playback_sync","group":{"id":"k3","leader":{"id":"b","player":"pb","output":true},""" +
            """"members":[{"id":"b","player":"pb","output":true}]},"handover":{"from":"a","reason":"%s",""" +
            """"queue":{"items":[$song],"index":0},"state":%s}}"""
        val withState = playback(
            frame.format(
                "gone",
                """{"group":"k3","track":$song,"index":0,"position":10.0,"at":1000.5,"playing":true,""" +
                    """"latency":0.04,"out":true}""",
            ),
        ) as PlaybackLiveEvent.Sync
        val handover = withState.handover!!
        assertEquals("a", handover.from)
        assertEquals(HandoverReason.Gone, handover.reason)
        assertEquals(1, handover.queue!!.items.size)
        assertEquals(1000.5, handover.state!!.atMs, 0.0)
        assertTrue(handover.state!!.out)

        val noState = playback(frame.format("take", "null")) as PlaybackLiveEvent.Sync
        assertEquals(HandoverReason.Take, noState.handover!!.reason)
        assertNull(noState.handover!!.state)
        assertEquals(HandoverReason.Output, PlaybackFrames.handoverReason("output"))
        assertEquals(HandoverReason.Claim, PlaybackFrames.handoverReason("claim"))
        assertEquals(HandoverReason.Leave, PlaybackFrames.handoverReason("leave"))
    }

    @Test
    fun `sync_state without out is a decode-instant state`() {
        val event = playback(
            """{"type":"sync_state","group":"k3","track":$song,"index":2,"position":54.2,"at":1767225600190.2,""" +
                """"playing":true,"latency":0.04}""",
        ) as PlaybackLiveEvent.LeaderState
        assertFalse(event.state.out)
        assertEquals(2, event.state.index)
        assertEquals(1767225600190.2, event.state.atMs, 0.0)
        assertEquals("k3", event.state.group)
    }

    @Test
    fun `clock_pong takes t3 from the arrival clock`() {
        val event = playback(
            """{"type":"clock_pong","t0":100.5,"t1":200.25,"t2":200.5,"server":200.25}""",
            receivedMs = 123.0,
        ) as PlaybackLiveEvent.ClockPong
        assertEquals(PlaybackLiveEvent.ClockPong(100.5, 200.25, 200.5, 123.0), event)
    }

    @Test
    fun `malformed or unrelated frames are ignored`() {
        assertNull(LiveUpdatesClient.parse("""{"type":"clock_pong"}"""))
        assertNull(LiveUpdatesClient.parse("""{"type":"playback_state","session":"x"}"""))
        assertNull(LiveUpdatesClient.parse("""{"type":"podcast_thing"}"""))
        assertEquals(LiveEvent.LikesChanged, LiveUpdatesClient.parse("""{"type":"likes"}"""))
    }

    @Test
    fun `the frames the app sends`() {
        val presence = NetworkJson.parseToJsonElement(PlaybackFrames.presence(autoSync = false, volume = 0.855f))
            .jsonObject
        assertEquals("presence", presence["type"]!!.jsonPrimitive.content)
        assertFalse(presence["auto_sync"]!!.jsonPrimitive.boolean)
        assertEquals(0.86, presence["volume"]!!.jsonPrimitive.double, 0.0)
        val noVolume = NetworkJson.parseToJsonElement(PlaybackFrames.presence(true, null)).jsonObject
        assertFalse(noVolume.containsKey("volume"))

        val ping = NetworkJson.parseToJsonElement(PlaybackFrames.clockPing(1234.5)).jsonObject
        assertEquals("clock_ping", ping["type"]!!.jsonPrimitive.content)
        assertEquals(1234.5, ping["t0"]!!.jsonPrimitive.double, 0.0)

        val state = SyncState(
            group = "k3",
            track = SyncedSong("t1", "a/b.mp3", "Roads", "Portishead", "Dummy", 305.0),
            index = 0,
            positionSeconds = 12.5,
            atMs = 1000.0,
            playing = true,
            latencySeconds = 4.0,
            out = false,
        )
        val sent = NetworkJson.parseToJsonElement(PlaybackFrames.syncState(state)).jsonObject
        assertEquals("sync_state", sent["type"]!!.jsonPrimitive.content)
        assertEquals(1.0, sent["latency"]!!.jsonPrimitive.double, 0.0)
        assertFalse(sent.containsKey("out"))
        assertEquals("t1", (sent["track"] as JsonObject)["track_id"]!!.jsonPrimitive.content)
        assertTrue(
            NetworkJson.parseToJsonElement(PlaybackFrames.syncState(state.copy(out = true))).jsonObject
                .getValue("out").jsonPrimitive.boolean,
        )
    }
}
