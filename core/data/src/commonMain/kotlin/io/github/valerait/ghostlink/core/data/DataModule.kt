package io.github.valerait.ghostlink.core.data

import io.github.valerait.ghostlink.core.domain.repository.HistoryKeys
import io.github.valerait.ghostlink.core.domain.repository.PeerVerification
import org.koin.core.module.Module
import org.koin.dsl.module

/**
 * Репозитории на Firebase. Нужны platformModule из core:platform и CoroutineScope процесса;
 * FirebaseApp платформа инициализирует до старта Koin.
 *
 * @param emulatorHost адрес локального Firebase Emulator; null — настоящий проект.
 */
fun dataModule(emulatorHost: String? = null): Module =
    module {
        single<AccountKeyStore> { SecureAccountKeyStore(get()) }
        single {
            FirebaseBackend(
                keys = get(),
                scope = get(),
                cacheDirectory = get(),
                emulatorHost = emulatorHost,
                thisDevice = get(),
                secureStore = get(),
            )
        }
        single { get<FirebaseBackend>().auth }
        single { get<FirebaseBackend>().users }
        single { get<FirebaseBackend>().chats }
        single { get<FirebaseBackend>().devices }
        single { get<FirebaseBackend>().links }
        single { get<FirebaseBackend>().media }
        single { checkNotNull(get<FirebaseBackend>().historyKeys) }
        single<HistoryKeys> { get<FirebaseHistoryKeys>() }
        single<PeerVerification> { get<FirebaseHistoryKeys>() }
    }

/** Адрес Worker из worker/README.md, раздел «Развёртывание». */
internal const val MEDIA_WORKER_URL = "https://ghostlink.rangervalera.workers.dev"
