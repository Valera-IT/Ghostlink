import SwiftUI
import BackgroundTasks
import UserNotifications
import FirebaseCore
import FirebaseCrashlytics
import GhostlinkKit

@main
struct GhostlinkApp: App {
    @UIApplicationDelegateAdaptor(AppDelegate.self) private var appDelegate
    @Environment(\.scenePhase) private var scenePhase
    @StateObject private var calls = AudioCalls()

    init() {
        // Конфиг Firebase лежит в бандле, только если GoogleService-Info.plist был рядом с project.yml при сборке.
        let hasFirebase = Bundle.main.path(forResource: "GoogleService-Info", ofType: "plist") != nil
        // До первого обращения к Firebase из Kotlin: GitLive берёт уже настроенное приложение.
        if hasFirebase { FirebaseApp.configure() }
        let version = Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? ""
        GhostlinkKt.start(
            demoMode: !hasFirebase,
            versionName: version,
            crashReporter: hasFirebase ? CrashlyticsReporter() : nil
        )
    }

    private func callButton(_ title: String, icon: String, color: Color, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            VStack(spacing: 10) {
                Image(systemName: icon).font(.system(size: 28, weight: .semibold))
                    .frame(width: 72, height: 72).background(color, in: Circle())
                Text(title).font(.caption)
            }.foregroundStyle(.white)
        }.accessibilityLabel(title)
    }

    var body: some Scene {
        WindowGroup {
            ComposeView()
                .onAppear {
                    GhostlinkKt.setCallHandler { chat, peer, name in calls.call(chat: chat, peer: peer, name: name) }
                    if FirebaseApp.app() != nil { calls.observe() }
                }
                .fullScreenCover(isPresented: $calls.active, onDismiss: { calls.end() }) {
                    ZStack {
                        Color(red: 0.06, green: 0.06, blue: 0.08).ignoresSafeArea()
                        VStack(spacing: 20) {
                            Spacer()
                            Group {
                                if let avatar = calls.avatar {
                                    Image(uiImage: avatar).resizable().scaledToFill()
                                } else {
                                    Circle().fill(Color.gray.opacity(0.65))
                                        .overlay(Text(String(calls.name.prefix(1)).uppercased()).font(.system(size: 64, weight: .semibold)))
                                }
                            }.frame(width: 200, height: 200).clipShape(Circle()).foregroundStyle(.white)
                            Text(calls.name).font(.largeTitle.bold()).foregroundStyle(.white)
                            Text(calls.status).foregroundStyle(.white.opacity(0.7))
                            Spacer()
                            if calls.incoming {
                                HStack(spacing: 80) {
                                    callButton("Отклонить", icon: "phone.down.fill", color: .red) { calls.end() }
                                    callButton("Ответить", icon: "phone.fill", color: .green) { calls.start() }
                                }
                            } else {
                                HStack(spacing: 40) {
                                    callButton(calls.muted ? "Включить" : "Микрофон", icon: calls.muted ? "mic.slash.fill" : "mic.fill", color: .gray) { calls.toggleMute() }
                                    callButton(calls.speakerEnabled ? "К уху" : "Динамик",
                                               icon: calls.speakerEnabled ? "speaker.wave.2.fill" : "speaker.fill",
                                               color: calls.speakerEnabled ? .blue : .gray) { calls.toggleSpeaker() }
                                    callButton("Завершить", icon: "phone.down.fill", color: .red) { calls.end() }
                                }
                            }
                            Spacer().frame(height: 48)
                        }
                    }.interactiveDismissDisabled()
                }
                .ignoresSafeArea(.all)
                .onOpenURL { url in GhostlinkKt.openUrl(url: url.absoluteString) }
        }
        .onChange(of: scenePhase) { phase in
            if phase == .background {
                BackgroundRefreshKt.appDidEnterBackground()
                BackgroundRefresh.schedule()
            }
        }
    }
}

/**
 * Фоновое обновление вместо push (этап 6.12): без Apple Developer APNs недоступен. Уходя в фон, просим iOS
 * разбудить приложение не раньше чем через 15 минут; когда именно и будить ли вообще, решает система.
 */
enum BackgroundRefresh {
    static let taskId = "io.github.valerait.ghostlink.refresh"

    /** До конца didFinishLaunching, иначе iOS не отдаст задачу приложению. */
    static func register() {
        BGTaskScheduler.shared.register(forTaskWithIdentifier: taskId, using: nil) { task in
            handle(task as! BGAppRefreshTask)
        }
    }

    static func schedule() {
        let request = BGAppRefreshTaskRequest(identifier: taskId)
        request.earliestBeginDate = Date(timeIntervalSinceNow: 15 * 60)
        // Не вышло (симулятор, выключено «Обновление контента») — значит, уведомлений в фоне не будет.
        try? BGTaskScheduler.shared.submit(request)
    }

    private static func handle(_ task: BGAppRefreshTask) {
        // Каждое пробуждение заказывает следующее.
        schedule()
        let check = Task {
            try? await BackgroundRefreshKt.checkNewMessages()
            task.setTaskCompleted(success: true)
        }
        task.expirationHandler = { check.cancel() }
    }
}

final class AppDelegate: NSObject, UIApplicationDelegate, UNUserNotificationCenterDelegate {
    func application(
        _ application: UIApplication,
        didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]? = nil
    ) -> Bool {
        BackgroundRefresh.register()
        UNUserNotificationCenter.current().delegate = self
        return true
    }

    /** Нажатое уведомление открывает свой чат. */
    func userNotificationCenter(
        _ center: UNUserNotificationCenter,
        didReceive response: UNNotificationResponse,
        withCompletionHandler completionHandler: @escaping () -> Void
    ) {
        if let link = response.notification.request.content.userInfo[BackgroundRefreshKt.LINK_KEY] as? String {
            GhostlinkKt.openUrl(url: link)
        }
        completionHandler()
    }

    /** Приложение на экране: новое сообщение и так видно, баннер не нужен. */
    func userNotificationCenter(
        _ center: UNUserNotificationCenter,
        willPresent notification: UNNotification,
        withCompletionHandler completionHandler: @escaping (UNNotificationPresentationOptions) -> Void
    ) {
        completionHandler([])
    }
}

/** Весь UI — Compose Multiplatform из GhostlinkKit. */
struct ComposeView: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController {
        GhostlinkKt.MainViewController()
    }

    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {}
}

/**
 * Необработанное исключение Kotlin: Crashlytics сам видит только SIGABRT без кадров Kotlin,
 * поэтому до падения записываем исключение с адресами его стека — символы подставит dSYM.
 */
final class CrashlyticsReporter: CrashReporter {
    func recordFatal(name: String, reason: String, addresses: [KotlinLong]) {
        let model = ExceptionModel(name: name, reason: reason)
        model.stackTrace = addresses.map { StackFrame(address: UInt(bitPattern: Int($0.int64Value))) }
        Crashlytics.crashlytics().record(exceptionModel: model)
    }
}
