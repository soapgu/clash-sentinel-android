package com.soapgu.clashsentinel.di

import android.content.Context
import com.soapgu.clashsentinel.data.local.db.DiagnosisDao
import com.soapgu.clashsentinel.data.local.db.EventDao
import com.soapgu.clashsentinel.data.local.db.HealthDao
import com.soapgu.clashsentinel.data.local.db.SiteDao
import com.soapgu.clashsentinel.data.local.secure.SecureConfigStore
import com.soapgu.clashsentinel.data.local.secure.SettingsStore
import com.soapgu.clashsentinel.data.network.AndroidPhysicalNetworkProvider
import com.soapgu.clashsentinel.data.network.MihomoControllerClient
import com.soapgu.clashsentinel.data.network.MihomoControllerGateway
import com.soapgu.clashsentinel.data.network.NetworkClients
import com.soapgu.clashsentinel.data.network.PhysicalNetworkProvider
import com.soapgu.clashsentinel.data.subscription.SubscriptionFetcher
import com.soapgu.clashsentinel.data.subscription.SubscriptionGateway
import com.soapgu.clashsentinel.data.subscription.SubscriptionParser
import com.soapgu.clashsentinel.domain.diagnosis.DiagnosisEngine
import com.soapgu.clashsentinel.domain.diagnosis.SocketTcpPortProber
import com.soapgu.clashsentinel.domain.diagnosis.TcpPortProber
import com.soapgu.clashsentinel.domain.dns.DnsCandidateDiscoverer
import com.soapgu.clashsentinel.domain.dns.DnsWireCodec
import com.soapgu.clashsentinel.domain.dns.MultiSourceDnsDiscoverer
import com.soapgu.clashsentinel.domain.dns.NativeDnsClient
import com.soapgu.clashsentinel.domain.health.HealthCheckEngine
import com.soapgu.clashsentinel.domain.health.OpenAiStatusParser
import com.soapgu.clashsentinel.domain.health.SiteProber
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {

    @Provides
    @Singleton
    fun providePhysicalNetworkProvider(
        @ApplicationContext context: Context,
    ): PhysicalNetworkProvider = AndroidPhysicalNetworkProvider(context)

    @Provides
    @Singleton
    fun provideNetworkClients(): NetworkClients = NetworkClients()

    @Provides
    @Singleton
    fun provideMihomoControllerGateway(
        networkClients: NetworkClients,
    ): MihomoControllerGateway = MihomoControllerClient(networkClients)

    @Provides
    @Singleton
    fun provideSubscriptionGateway(
        @ApplicationContext context: Context,
        physicalNetworkProvider: PhysicalNetworkProvider,
        networkClients: NetworkClients,
    ): SubscriptionGateway = SubscriptionFetcher(
        cacheDir = context.filesDir,
        physicalNetworkProvider = physicalNetworkProvider,
        networkClients = networkClients,
    )

    @Provides
    @Singleton
    fun provideSubscriptionParser(): SubscriptionParser = SubscriptionParser()

    @Provides
    @Singleton
    fun provideOpenAiStatusParser(): OpenAiStatusParser = OpenAiStatusParser()

    @Provides
    @Singleton
    fun provideSiteProber(
        openAiStatusParser: OpenAiStatusParser,
    ): SiteProber = SiteProber(openAiStatusParser = openAiStatusParser)

    @Provides
    @Singleton
    fun provideTcpPortProber(): TcpPortProber = SocketTcpPortProber()

    @Provides
    @Singleton
    fun provideDnsWireCodec(): DnsWireCodec = DnsWireCodec()

    @Provides
    @Singleton
    fun provideNativeDnsClient(
        codec: DnsWireCodec,
        networkClients: NetworkClients,
    ): NativeDnsClient = NativeDnsClient(codec = codec, networkClients = networkClients)

    @Provides
    @Singleton
    fun provideDnsCandidateDiscoverer(
        nativeDnsClient: NativeDnsClient,
        controllerGateway: MihomoControllerGateway,
    ): DnsCandidateDiscoverer = MultiSourceDnsDiscoverer(
        nativeDnsClient = nativeDnsClient,
        controllerGateway = controllerGateway,
    )

    @Provides
    @Singleton
    fun provideHealthCheckEngine(
        physicalNetworkProvider: PhysicalNetworkProvider,
        networkClients: NetworkClients,
        controllerGateway: MihomoControllerGateway,
        siteProber: SiteProber,
        tcpPortProber: TcpPortProber,
        healthDao: HealthDao,
        siteDao: SiteDao,
        diagnosisDao: DiagnosisDao,
        eventDao: EventDao,
        settingsStore: SettingsStore,
        secureConfigStore: SecureConfigStore,
    ): HealthCheckEngine = HealthCheckEngine(
        physicalNetworkProvider = physicalNetworkProvider,
        networkClients = networkClients,
        controllerGateway = controllerGateway,
        siteProber = siteProber,
        tcpPortProber = tcpPortProber,
        healthDao = healthDao,
        siteDao = siteDao,
        diagnosisDao = diagnosisDao,
        eventDao = eventDao,
        settingsStore = settingsStore,
        secureConfigStore = secureConfigStore,
    )

    @Provides
    @Singleton
    fun provideDiagnosisEngine(
        physicalNetworkProvider: PhysicalNetworkProvider,
        controllerGateway: MihomoControllerGateway,
        subscriptionGateway: SubscriptionGateway,
        subscriptionParser: SubscriptionParser,
        dnsDiscoverer: DnsCandidateDiscoverer,
        tcpPortProber: TcpPortProber,
        diagnosisDao: DiagnosisDao,
        eventDao: EventDao,
        settingsStore: SettingsStore,
        secureConfigStore: SecureConfigStore,
    ): DiagnosisEngine = DiagnosisEngine(
        physicalNetworkProvider = physicalNetworkProvider,
        controllerGateway = controllerGateway,
        subscriptionGateway = subscriptionGateway,
        subscriptionParser = subscriptionParser,
        dnsDiscoverer = dnsDiscoverer,
        tcpPortProber = tcpPortProber,
        diagnosisDao = diagnosisDao,
        eventDao = eventDao,
        settingsStore = settingsStore,
        secureConfigStore = secureConfigStore,
    )
}
