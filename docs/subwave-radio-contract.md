# Optional SUB/WAVE radio client contract

This is the first part of the Android integration proposed in issue #79.
It follows server PR henriquesebastiao/downtify#766.

The authenticated RadioApi retains the pairing client's origin and token.
Status is an HTTP Response so an older or disabled server's 404 can be handled
as an unavailable capability. The prepare call requires the server's control
header. No new station credential is accepted by the phone.

RadioTrackTimeline schedules title and cover changes on a media position.
The caller supplies transition_wait_ms reduced by time since the HTTP response
was sampled. Repeated polls must not postpone an already scheduled title.
Create a new timeline when starting a new connection, replacing a programme
or changing account. Stalls must leave the media clock stationary.

This patch prepares the network and timing components. It does not expose a
Radio screen or start playback. Connecting these components to the single
Media3 player and restoring the saved music queue is the next contribution.
