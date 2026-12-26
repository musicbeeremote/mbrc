# V4 behavior baseline

[Android #451](https://github.com/musicbeeremote/mbrc/issues/451) starts from Android `ffa5a913` and the [plugin 1.5.0 contract](https://github.com/musicbeeremote/mbrc-plugin/blob/60935916818842cf2fb6751fa7cbb4cc95d826f1/docs/protocol.md). The fixtures are synthetic. They use no device, personal library or saved host.

## Fixture manifest

The [networking tests](../core/networking/src/test/kotlin/com/kelsos/mbrc/core/networking) use a loopback socket for framing and virtual time for application behavior. ScriptedV4Peer accepts one connection, checks each request with its CRLF terminator, sends scripted responses and checks EOF. Its timeouts bound stalled reads. The scripts freeze Android's outbound serialization, including key order. A deliberate serialization change may need a fixture review even if the server accepts it.

| Initial condition | Action | Observable result |
| --- | --- | --- |
| New main socket, synthetic client ID | Declare Android, accept MusicBee and select version 4 with broadcasts | One init, then track, rating, Last.fm, status, cover marker and lyrics in order. Server ping gets one empty pong. Remote EOF closes the socket. |
| Connected with status Playing, volume text “40” | Pause once, then deliver server confirmation | Volume is 40. State stays playing until one pause reaches the peer and the server confirms paused. |
| Playing synthetic track | Publish zero then an empty rating | Bomb followed by unrated. |
| New connection | Refuse admission, deliver status, then reconnect | Notify the user, ignore status while offline and initialize once on reconnect. |
| Bomb rating | Love, ban and undo | Feedback changes independently of the bomb. |
| Volume 40 | Up, up, down before confirmation, then down and up while muted | Send 45, 50, 45, then only 5. |
| Connected queue | Move 0 to 3 then remove 0 | Both commands arrive once in order. |
| First 800 tracks received | Disconnect before page two | Deliver the first page and fail the stream. |
| No session | Verify reachability | A single verification exchange without player identification. |
| New auxiliary socket | Require a MusicBee greeting before sending the client ID and negotiating the version | Accept integer versions 2 through 4. Reject a premature confirmation, duplicate greeting, unsupported version or malformed value. |
| New auxiliary socket | End the stream before greeting or confirmation, send a blank greeting or deny access | Fail with IOException and close without waiting for another response. |
| New auxiliary socket, 801 tracks titled Été with unique library/Track-N.flac sources | Browse all tracks | Broadcasts disabled, offsets 0 and 800 on one connection, all 801 paths once in order, then close. |
| New auxiliary socket | Request cover, then repeat separately with EOF instead of a reply | Status 200 and AQID (three placeholder bytes), or IOException. No image decoding in this fixture. |
| Two tracks advertised | Supply one track and truncate the page | Fail before publishing a partial page and close. |
| Buffered pause | Reconnect one millisecond before, at and after expiry | Only the first case replays, exactly once. |

See the plugin [handshake assertions](https://github.com/musicbeeremote/mbrc-plugin/blob/v1.5.0/packages/mbrc-core/tests/handshake.rs), [initial bundle](https://github.com/musicbeeremote/mbrc-plugin/blob/v1.5.0/packages/mbrc-core/src/server/commands/system.rs) and [V4 field types](https://github.com/musicbeeremote/mbrc-plugin/blob/v1.5.0/packages/mbrc-core/src/wire/v4.rs). The bundle case includes both optional notifications. The main socket test checks dispatch order and resulting track, rating, volume, artwork URI and lyrics. Cover storage and track persistence are simulated.

## Running and extending

Run `./gradlew :core:networking:testDebugUnitTest` for the networking baseline and `./gradlew testAll` for feature coverage. Use the repository's offline verifier where required. For a second client, subclass PlaybackContract and provide its Session adapter. Keep protocol assertions inside the adapter. Drive actual application intents and observe StateFlow. A test peer must confirm a command only after checking its count and arguments.

To reproduce the negative control, temporarily omit the call to `client.send(PlaybackCommand.Pause)` in the test adapter, then call it twice instead. The same pause scenario must report a missing and an unexpected command respectively. Restore the single call before the normal run.

## Acceptance checklist

The 27 rows follow #451. The test column identifies automated coverage of the relevant layer. The last column records integration checks that still need a real host or device for [#455](https://github.com/musicbeeremote/mbrc/issues/455). Use a disposable library for writes. Record the app and plugin revisions, initial state, action and observed result for each run. Restore the starting settings and playback state.

| Scenario | Automated coverage | Remaining live check and reason |
| --- | --- | --- |
| Discovery and verification | DiscoveryScanTest, RequestManagerHandshakeTest | Check sender fallback and wrong host on a LAN because loopback bypasses multicast routing. |
| Startup and init | MessageHandlerTest, V4PlaybackContractTest | Reconnect through Android lifecycle changes and check one active session. |
| Plugin version | PluginUpdateCheckUseCaseImplTest | Check compatibility version 1.4.1.0 reported by plugin 1.5.0 independently of its build. |
| Keepalive | MessageHandlerTest, SocketActivityCheckerTest | Suspend Wi-Fi to test actual device power management. |
| Refusal and unknown messages | V4PlaybackContractTest, MessageHandlerTest | Check a denied host and visible error because the fixture injects the refusal. |
| Player state | PlayerStatusActionsTest, V4PlaybackContractTest | Check player, Media3 and widget agreement after background resume. |
| Transport controls | LegacyPlaybackControlsTest, MediaIntentHandlerTest, MiniControlViewModelTest, V4PlaybackContractTest | Exercise notification, headset and widget actions once each to check Android routing. |
| Next and previous | UpdateNowPlayingTrackTest, MediaIntentHandlerTest | Repeat the same file twice and verify MusicBee advances to the correct occurrence. |
| Volume and mute | V4PlaybackContractTest, VolumeModifyUseCaseImplTest, RemotePlayerTest | Check hardware keys, sliders and muted playback at low volume because routing and unmute depend on the host. |
| Shuffle and repeat | PlayerStatusActionsTest, PlayerViewModelTest | Check delayed AutoDJ transitions against MusicBee. |
| Scrobbling | PlayerStatusActionsTest, PlayerViewModelTest | Verify a missing Last.fm account is handled by the host. |
| Outputs | OutputSelectionViewModelTest, ApiBaseMalformedReplyTest | Switch between real output devices and back to verify host enumeration. |
| Current track | UpdateNowPlayingTrackTest, ArtistDisplayTest | Check the album artist preference and changing radio metadata on the same URL. |
| Position and seek | RemotePlayerTest, LyricsViewModelTest | Compare position after desktop seek and resume with the actual playback clock. |
| Details | UpdateNowPlayingDetailsTest | Change track while details load to check real host timing. |
| Lyrics | UpdateLyricsTest, LyricsViewModelTest | Check delayed and absent lyrics from a live provider. |
| Artwork | RequestManagerHandshakeTest, CoverHandlerImplTest | Check actual image decoding and delayed stream art in notifications. |
| Ratings | LegacyPlaybackControlsTest, V4PlaybackContractTest, RatingDialogViewModelTest, UpdateRatingTest | Verify bomb, half stars and clear after reloading the file because the fake has no tag store. |
| Last.fm feedback | V4PlaybackContractTest, UpdateLfmRatingTest, PlayerViewModelTest | With a test account check love, ban and undo independently of stars. |
| Queue listing and changes | NowPlayingRepositoryTest, NowPlayingViewModelTest | Confirm shuffle order and current highlight with duplicates in MusicBee. |
| Queue play, move and remove | V4PlaybackContractTest, NowPlayingViewModelTest, QueueEntryTest, SelfMutationTrackerTest | Edit a filtered queue and verify desktop ordering after moves in both directions. |
| Queue selection | QueueHandlerTest, QueueMenuTest | Verify next, last, now and add-all with selected start. Check grid menu, long press and browsing independently on a phone. |
| Library browse and sync | RequestManagerHandshakeTest, ApiBaseTest, LibrarySyncUseCaseImplTest, TrackRepositoryTest, PagedListSyncRaceTest, GenreTapActionTest, FastScrollbarTest | Interrupt a large sync and verify search, album artists, genre destinations and scrolling on device. |
| Album artwork | CoverCacheTest, ApiBaseMalformedReplyTest | Check recovery after fast scrolling while the plugin builds its cache. |
| Play all | LibraryViewModelTest | Run normal and shuffled playback in a disposable library to check desktop queue replacement. |
| Playlists | PlaylistRepositoryTest, PlaylistViewModelTest | Play two same-named playlists with different identifiers and verify their contents on the host. |
| Radio | RadioViewModelTest, QueueHandlerTest | Play a test station to check streaming, unknown duration and delayed metadata. |
