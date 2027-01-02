# Architecture

This document describes the architecture of the MusicBee Remote Android application.

## Overview

MusicBee Remote is an Android app for controlling MusicBee music player via a companion plugin. The app communicates with the plugin over TCP using a JSON-based protocol.

## Module Structure

```
app/                    # Main application, navigation, DI setup
│
├── core/
│   ├── common/        # Shared utilities, state classes, base classes
│   ├── ui/            # Design system, theme, shared Compose components
│   ├── data/          # Room database, repositories, entities
│   ├── networking/    # TCP client, protocol handling, message serialization
│   ├── platform/      # Android platform integrations (notifications, services)
│   └── queue/         # Queue management use cases
│
└── feature/
    ├── library/       # Library browsing (artists, albums, tracks, genres)
    ├── playback/      # Player controls, now playing, lyrics
    ├── settings/      # App settings, connection management
    ├── content/       # Radio stations, playlists
    ├── misc/          # Output selection, miscellaneous features
    ├── minicontrol/   # Mini player control bar
    └── widgets/       # Home screen widgets (Glance)
```

### Dependency Rules

- `app` depends on all `feature/*` and `core/*` modules
- `feature/*` modules depend on `core/*` modules only
- `core/*` modules depend on `core/common` only
- No circular dependencies between modules

## Layered Architecture

```
┌─────────────────────────────────────────────────────────────┐
│                        UI Layer                             │
│  Jetpack Compose screens and components                     │
│  - Stateless composables receive state, emit events         │
│  - collectAsStateWithLifecycle() for Flow collection        │
├─────────────────────────────────────────────────────────────┤
│                     ViewModel Layer                         │
│  - Exposes UI state via StateFlow                           │
│  - Handles user actions                                     │
│  - Coordinates between repositories and use cases           │
├─────────────────────────────────────────────────────────────┤
│                    Repository Layer                         │
│  - Single source of truth for data                          │
│  - Coordinates between remote and local data sources        │
│  - Exposes data as Flow for reactive updates                │
├─────────────────────────────────────────────────────────────┤
│                    Data Source Layer                        │
│  - Room database (local persistence)                        │
│  - TCP client (remote MusicBee plugin)                      │
└─────────────────────────────────────────────────────────────┘
```

## State Management

### Global State

Global application state is managed through dedicated StateFlow holders:

- **`AppState` / `AppStateFlow`**: Current playing track, position, player status
- **`ConnectionStateFlow`**: Connection status to MusicBee plugin

The player reads status, current track, position, rating and details through `PlayerObservation`. `ClientObservation` adds connection state. Koin binds both to one `LegacyClient` in `core/networking`. It exposes the existing publishers’ StateFlows directly. Collecting them starts no connection, command pump or additional state cache. Mini controls, Queue, Radio, widgets and media sessions use the same player observation. Lyrics uses `LyricsObservation`, which adds the lyrics flow to that view of the player.

The same client provides `PlaybackControls` for player, lyrics, mini controls and Android media actions. Suspending callers use `send`. Receivers use `enqueue` to submit to the existing outgoing queue. The V4 adapter resolves the command handler on first use and maps feedback changes to the required sequence. Switching directly between love and ban sends a clear followed by the new mark. Volume buttons and sliders share the existing `VolumeModifyUseCase` singleton.

`TrackRating.stars` is unavailable until a rating arrives. An explicit clear produces `StarRating.Unrated`, zero produces `Bomb`, and `Stars` accepts half-star increments through five. Last.fm feedback is independent. V4 applies these actions to the current track and offers no track identity guard.

### Queue and catalog boundaries

Production feature modules depend on client contracts in `core/common`. Tests may
use V4 adapters with fake API responses. Detekt rejects direct networking and
raw player state imports in features, app UI, services and the widget observer.

Connection lifecycle, discovery, host resolution and UI notices use shared
contracts. The app binds the V4 implementations in `core/networking` and keeps
the protocol callbacks in its adapters. The service limits retries to five attempts within a shared three-minute budget.
Connect links are parsed locally before confirmation. Only the host resolver
probes candidates. A future client must supply its own probe and transport
bindings while preserving the shared connection generation and player state.

`QueueHandler` resolves queries through `TrackRepository` and preserves order, repeated
paths and the selected start. `QueueWriter` reports the plugin's response. Queue edits,
playlist playback and play-all only submit commands. V4 plays a one-based position
but removes and moves zero-based indices. A move destination is the final index.
Room uses one-based positions.

The connection generation is local. It changes on entering Connected, invalidating
pending searches, removals and drags across reconnects. V4 cannot check for a concurrent
desktop edit or confirm an edit after a lost connection. Never replay a stale index.
A V6 client must keep the opaque queue version from the page, discard stale pages,
and refresh the list and playback state after an uncertain result.

Catalog flows preserve page boundaries. A failed or cancelled sync retains unvisited
rows. Artwork requests retain the album and hash. An unchanged or missing result
leaves the cached file alone. Outputs distinguish a successful empty list from a
connection failure.

### Feature State

Each feature uses ViewModels with:

- `StateFlow<T>` for UI state
- `SharedFlow<UiMessage>` for one-time events (snackbars, navigation)

Example pattern:
```kotlin
class PlayerViewModel(...) : ViewModel() {
    private val _state = MutableStateFlow(PlayerState())
    val state: StateFlow<PlayerState> = _state.asStateFlow()
}
```

## Protocol Communication

The app communicates with MusicBee via a TCP socket connection:

```
┌──────────────┐         TCP/JSON          ┌──────────────────┐
│  Android App │ ◄─────────────────────────► │  MusicBee Plugin │
└──────────────┘                            └──────────────────┘
```

### Message Flow

1. **Outgoing**: `UserActionUseCase` → `ClientConnectionUseCase` → TCP Socket
2. **Incoming**: TCP Socket → Message Handler → State Updates → UI

### Protocol Format

Messages are JSON-serialized using Moshi:
```json
{"context": "player", "data": "Android"}
```

## Dependency Injection

Koin is used for dependency injection:

- Module definitions in each feature/core module
- `viewModelOf()` for ViewModel registration
- `koinViewModel()` in Compose for ViewModel retrieval

### Coroutine Dispatchers

Always inject `AppCoroutineDispatchers` instead of using `Dispatchers.*` directly:

```kotlin
class MyRepository(private val dispatchers: AppCoroutineDispatchers) {
    suspend fun fetch() = withContext(dispatchers.io) { ... }
}
```

This enables testing with `TestCoroutineDispatcher`.

## Data Persistence

### Room Database

- Entities for library content (tracks, albums, artists, genres)
- DAOs return `Flow<T>` for reactive updates
- Paging 3 integration for large lists

### Paging

Library repositories use `paged` with `PagedLoading.JUMPABLE`. Room supplies the total row count so
Paging can reserve slots for unloaded items and refresh near a distant slot. Paging drops pages
outside the active window. A sync can shift offsets before Room delivers an invalidation, so
`LibraryPagingSource` checks for duplicate row keys near each load. It forgets keys at reloaded
offsets so scrolling back can restore evicted rows.

Long lists keep the thumb visible. During a drag, placeholders cover the loaded rows without
disposing their content. The list moves only on release. Unloaded destination rows keep their
placeholders until Paging delivers the data. Browse tabs derive section labels from Room counts
in the active sort order. Keep the grouping, filtering and primary sort expression in each
section query aligned with its paging query. Search and drilldown screens omit labels.

## Navigation

Single-Activity architecture with Compose Navigation:

- `NavHost` in `RemoteApp.kt`
- Feature screens are navigation destinations
- Bottom navigation for main sections

## Key Patterns

| Pattern | Usage |
|---------|-------|
| MVVM | UI ↔ ViewModel ↔ Repository |
| Repository | Data access abstraction |
| Use Case | Single business operations (e.g., `PathQueueUseCase`) |
| StateFlow | Reactive UI state |
| Paging 3 | Large list handling |

## Testing

- **Unit tests**: MockK for mocking, Turbine for Flow testing
- **Screenshot tests**: Compose screenshot testing for UI verification
- **Robolectric**: Android framework testing without device
