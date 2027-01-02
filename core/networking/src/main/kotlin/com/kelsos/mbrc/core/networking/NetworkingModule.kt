package com.kelsos.mbrc.core.networking

import android.app.Application
import android.net.ConnectivityManager
import android.net.nsd.NsdManager
import com.kelsos.mbrc.core.common.catalog.CatalogControls
import com.kelsos.mbrc.core.common.catalog.ContentCatalog
import com.kelsos.mbrc.core.common.catalog.LibraryCatalog
import com.kelsos.mbrc.core.common.catalog.Outputs
import com.kelsos.mbrc.core.common.catalog.PlaybackCatalog
import com.kelsos.mbrc.core.common.catalog.QueueControls
import com.kelsos.mbrc.core.common.catalog.QueueWriter
import com.kelsos.mbrc.core.common.client.DroppedCommandNotice
import com.kelsos.mbrc.core.common.client.UiMessageQueue
import com.kelsos.mbrc.core.common.connection.ClientConnectionManager
import com.kelsos.mbrc.core.common.connection.ClientConnectionUseCase
import com.kelsos.mbrc.core.common.connection.RemoteServiceDiscovery
import com.kelsos.mbrc.core.common.connectlink.HostResolver
import com.kelsos.mbrc.core.common.playback.PlaybackControls
import com.kelsos.mbrc.core.common.playback.VolumeModifyUseCase
import com.kelsos.mbrc.core.common.state.ClientObservation
import com.kelsos.mbrc.core.common.state.LyricsObservation
import com.kelsos.mbrc.core.common.state.PlayerObservation
import com.kelsos.mbrc.core.networking.api.ContentApi
import com.kelsos.mbrc.core.networking.api.ContentApiImpl
import com.kelsos.mbrc.core.networking.api.LibraryApi
import com.kelsos.mbrc.core.networking.api.LibraryApiImpl
import com.kelsos.mbrc.core.networking.api.OutputApi
import com.kelsos.mbrc.core.networking.api.OutputApiImpl
import com.kelsos.mbrc.core.networking.api.PlaybackApi
import com.kelsos.mbrc.core.networking.api.PlaybackApiImpl
import com.kelsos.mbrc.core.networking.api.QueueApi
import com.kelsos.mbrc.core.networking.api.QueueApiImpl
import com.kelsos.mbrc.core.networking.client.DroppedCommandNoticeImpl
import com.kelsos.mbrc.core.networking.client.MessageQueue
import com.kelsos.mbrc.core.networking.client.MessageQueueImpl
import com.kelsos.mbrc.core.networking.client.PendingCommandBuffer
import com.kelsos.mbrc.core.networking.client.UiMessageQueueImpl
import com.kelsos.mbrc.core.networking.connectlink.PluginProbe
import com.kelsos.mbrc.core.networking.connectlink.ReachableHostFinder
import com.kelsos.mbrc.core.networking.connectlink.SocketPluginProbe
import com.kelsos.mbrc.core.networking.data.DeserializationAdapter
import com.kelsos.mbrc.core.networking.data.DeserializationAdapterImpl
import com.kelsos.mbrc.core.networking.data.SerializationAdapter
import com.kelsos.mbrc.core.networking.data.SerializationAdapterImpl
import com.kelsos.mbrc.core.networking.discovery.AndroidMdnsBrowser
import com.kelsos.mbrc.core.networking.discovery.DiscoveryTiming
import com.kelsos.mbrc.core.networking.discovery.LocalInterface
import com.kelsos.mbrc.core.networking.discovery.MdnsBrowser
import com.kelsos.mbrc.core.networking.discovery.MulticastSockets
import com.kelsos.mbrc.core.networking.discovery.NetworkInterfaces
import com.kelsos.mbrc.core.networking.discovery.RemoteServiceDiscoveryImpl
import com.kelsos.mbrc.core.networking.discovery.Subnet
import com.kelsos.mbrc.core.networking.protocol.Clock
import com.kelsos.mbrc.core.networking.protocol.SelfMutationConfig
import com.kelsos.mbrc.core.networking.protocol.SelfMutationTracker
import com.kelsos.mbrc.core.networking.protocol.actions.ProtocolPingHandle
import com.kelsos.mbrc.core.networking.protocol.actions.ProtocolVersionUpdate
import com.kelsos.mbrc.core.networking.protocol.actions.SimpleLogCommand
import com.kelsos.mbrc.core.networking.protocol.actions.UpdateCover
import com.kelsos.mbrc.core.networking.protocol.actions.UpdateLastFm
import com.kelsos.mbrc.core.networking.protocol.actions.UpdateLfmRating
import com.kelsos.mbrc.core.networking.protocol.actions.UpdateLyrics
import com.kelsos.mbrc.core.networking.protocol.actions.UpdateMute
import com.kelsos.mbrc.core.networking.protocol.actions.UpdateNowPlayingDetails
import com.kelsos.mbrc.core.networking.protocol.actions.UpdateNowPlayingList
import com.kelsos.mbrc.core.networking.protocol.actions.UpdateNowPlayingTrack
import com.kelsos.mbrc.core.networking.protocol.actions.UpdateNowPlayingTrackMoved
import com.kelsos.mbrc.core.networking.protocol.actions.UpdateNowPlayingTrackRemoval
import com.kelsos.mbrc.core.networking.protocol.actions.UpdatePlayState
import com.kelsos.mbrc.core.networking.protocol.actions.UpdatePlaybackPositionCommand
import com.kelsos.mbrc.core.networking.protocol.actions.UpdatePlayerStatus
import com.kelsos.mbrc.core.networking.protocol.actions.UpdatePluginVersionCommand
import com.kelsos.mbrc.core.networking.protocol.actions.UpdateRating
import com.kelsos.mbrc.core.networking.protocol.actions.UpdateRepeat
import com.kelsos.mbrc.core.networking.protocol.actions.UpdateShuffle
import com.kelsos.mbrc.core.networking.protocol.actions.UpdateVolume
import com.kelsos.mbrc.core.networking.protocol.usecases.CommandFactory
import com.kelsos.mbrc.core.networking.protocol.usecases.CommandFactoryImpl
import com.kelsos.mbrc.core.networking.protocol.usecases.UserActionUseCase
import com.kelsos.mbrc.core.networking.protocol.usecases.UserActionUseCaseImpl
import com.kelsos.mbrc.core.networking.protocol.usecases.VolumeModifyUseCaseImpl
import java.net.Inet4Address
import java.net.MulticastSocket
import java.net.NetworkInterface
import org.koin.core.module.dsl.bind
import org.koin.core.module.dsl.factoryOf
import org.koin.core.module.dsl.singleOf
import org.koin.dsl.module

/**
 * Koin module for core networking dependencies.
 *
 * This module provides:
 * - API implementations for server communication
 * - Message queue and serialization
 * - Protocol actions for handling server messages
 * - Discovery service for finding MusicBee instances
 *
 * Required dependencies from other modules:
 * - [com.squareup.moshi.Moshi] - JSON serialization
 * - [com.kelsos.mbrc.core.common.utilities.coroutines.AppCoroutineDispatchers] - Coroutine dispatchers
 * - [ConnectionProvider] - Provides active connection settings
 * - [ClientIdProvider] - Provides client identification
 * - [DefaultConnectionProvider] - Provides default connection
 * - [LibrarySyncTrigger] - Triggers library sync after connection
 * - [ProtocolActionFactory] - Creates protocol actions
 * - Protocol action handlers (PlayerStateHandler, TrackChangeNotifier, etc.)
 */
val networkingModule = module {
  // Serialization
  singleOf(::SerializationAdapterImpl) { bind<SerializationAdapter>() }
  singleOf(::DeserializationAdapterImpl) { bind<DeserializationAdapter>() }

  single<PlaybackActionProvider> { PlaybackActionProvider { get<UserActionUseCase>() } }
  singleOf(::LegacyPlaybackControls)
  singleOf(::LegacyClient) {
    bind<PlayerObservation>()
    bind<LyricsObservation>()
    bind<ClientObservation>()
    bind<PlaybackControls>()
  }

  // Core networking
  single<Clock> { Clock { System.currentTimeMillis() } }
  single { SelfMutationConfig() }
  singleOf(::SelfMutationTracker)
  singleOf(::ApiBase)
  singleOf(::RequestManagerImpl) { bind<RequestManager>() }
  singleOf(::SocketActivityChecker)
  singleOf(::MessageQueueImpl) { bind<MessageQueue>() }
  singleOf(::UiMessageQueueImpl) { bind<UiMessageQueue>() }
  single<DroppedCommandNotice> { DroppedCommandNoticeImpl() }
  single {
    val droppedCommandNotice = get<DroppedCommandNotice>()
    PendingCommandBuffer(get(), onDiscarded = droppedCommandNotice::record)
  }

  // Connection management
  singleOf(::ClientConnectionManagerImpl) { bind<ClientConnectionManager>() }
  singleOf(::ClientConnectionUseCaseImpl) { bind<ClientConnectionUseCase>() }
  singleOf(::MessageHandlerImpl) { bind<MessageHandler>() }

  // Discovery
  single<MulticastSockets> { MulticastSockets { port -> MulticastSocket(port) } }
  single<NetworkInterfaces> {
    NetworkInterfaces {
      NetworkInterface.getNetworkInterfaces().toList().map { networkInterface ->
        LocalInterface(
          isUp = networkInterface.isUp,
          isLoopback = networkInterface.isLoopback,
          addresses = networkInterface.inetAddresses.toList()
        )
      }
    }
  }
  single<MdnsBrowser> {
    val connectivity = get<ConnectivityManager>()
    AndroidMdnsBrowser(get<Application>().getSystemService(NsdManager::class.java)) {
      connectivity.activeNetwork?.let { connectivity.getLinkProperties(it) }
        ?.linkAddresses?.firstOrNull { it.address is Inet4Address }
        ?.let { Subnet(it.address as Inet4Address, it.prefixLength) }
    }
  }
  single { DiscoveryTiming.SHIPPED }
  singleOf(::RemoteServiceDiscoveryImpl) { bind<RemoteServiceDiscovery>() }

  // Connect links (QR code)
  singleOf(::SocketPluginProbe) { bind<PluginProbe>() }
  singleOf(::ReachableHostFinder) { bind<HostResolver>() }

  // Domain-specific API implementations
  singleOf(::LegacyLibraryCatalog) { bind<LibraryCatalog>() }
  singleOf(::LibraryApiImpl) { bind<LibraryApi>() }
  singleOf(::LegacyQueueWriter) { bind<QueueWriter>() }
  singleOf(::LegacyQueueControls) { bind<QueueControls>() }
  singleOf(::LegacyCatalogControls) { bind<CatalogControls>() }
  singleOf(::QueueApiImpl) { bind<QueueApi>() }
  singleOf(::LegacyPlaybackCatalog) { bind<PlaybackCatalog>() }
  singleOf(::PlaybackApiImpl) { bind<PlaybackApi>() }
  singleOf(::LegacyContentCatalog) { bind<ContentCatalog>() }
  singleOf(::ContentApiImpl) { bind<ContentApi>() }
  singleOf(::LegacyOutputs) { bind<Outputs>() }
  singleOf(::OutputApiImpl) { bind<OutputApi>() }

  // Command factory
  single<CommandFactory> { CommandFactoryImpl { kClass -> get(kClass) } }

  // Use cases
  singleOf(::UserActionUseCaseImpl) { bind<UserActionUseCase>() }
  singleOf(::VolumeModifyUseCaseImpl) { bind<VolumeModifyUseCase>() }

  // Protocol actions
  factoryOf(::UpdateNowPlayingTrack)
  factoryOf(::UpdateCover)
  factoryOf(::UpdateRating)
  factoryOf(::UpdatePlayerStatus)
  factoryOf(::UpdatePlayState)
  factoryOf(::UpdateRepeat)
  factoryOf(::UpdateVolume)
  factoryOf(::UpdateMute)
  factoryOf(::UpdateShuffle)
  factoryOf(::UpdateLastFm)
  factoryOf(::UpdateLfmRating)
  factoryOf(::UpdateLyrics)
  factoryOf(::UpdateNowPlayingTrackMoved)
  factoryOf(::UpdateNowPlayingTrackRemoval)
  factoryOf(::UpdateNowPlayingList)
  factoryOf(::UpdateNowPlayingDetails)
  factoryOf(::UpdatePlaybackPositionCommand)
  factoryOf(::UpdatePluginVersionCommand)
  factoryOf(::ProtocolPingHandle)
  factoryOf(::SimpleLogCommand)
  factoryOf(::ProtocolVersionUpdate)
}
