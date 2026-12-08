# Optional SUB/WAVE radio

The side menu opens Radio. An admin pairing on a server with the SUB/WAVE connector can tap Listen. The existing Media3 session plays the live MP3 without writing it to the audio cache. Now Playing follows the broadcast metadata and offers Stop listening, which returns to the previous queue in pause.

Needs the server contract proposed in Downtify #766. With that server running and the connector enabled, pair a phone as an administrator, play a song, start Radio, wait for a track transition and stop. Verify the queue position and cover update. The Android Auto catalogue does not expose a radio selection.

Run `./gradlew spotlessCheck detekt lint testDebugUnitTest` for static and unit checks.
