import SwiftUI
import FirebaseAuth
import FirebaseFirestore
import WebKit
import AVFoundation

@MainActor
final class AudioCalls: NSObject, ObservableObject, WKScriptMessageHandler, WKNavigationDelegate, WKUIDelegate {
    @Published var name = ""
    @Published var avatar: UIImage?
    @Published var status = ""
    @Published var incoming = false
    @Published var active = false
    @Published var muted = false
    private var db: Firestore { Firestore.firestore() }
    private var ref: DocumentReference?
    private var listener: ListenerRegistration?
    private var incomingListener: ListenerRegistration?
    private var authListener: AuthStateDidChangeListenerHandle?
    private var web: WKWebView?
    private var offer: String?
    private var chat = ""
    private var peer = ""
    private let device = UUID().uuidString
    private var accepted = false
    private var iceServers: [[String: Any]] = [["urls": "stun:stun.cloudflare.com:3478"]]
    private var expiry: Task<Void, Never>?

    func observe() {
        guard authListener == nil else { return }
        authListener = Auth.auth().addStateDidChangeListener { [weak self] _, user in
            guard let self else { return }
            self.incomingListener?.remove(); self.incomingListener = nil
            if user != nil { self.observeIncoming() } else { self.end(signal: false) }
        }
    }

    private func observeIncoming() {
        guard let uid = Auth.auth().currentUser?.uid, incomingListener == nil else { return }
        incomingListener = db.collection("calls").whereField("callee", isEqualTo: uid).whereField("state", isEqualTo: "ringing")
            .addSnapshotListener { [weak self] snapshot, _ in
                guard let self, !self.active, let snapshot, !snapshot.metadata.isFromCache else { return }
                for doc in snapshot.documents {
                    let data = doc.data()
                    guard let created = data["created"] as? Timestamp, Date().timeIntervalSince(created.dateValue()) < 30,
                          let offer = data["offer"] as? String, let peer = data["caller"] as? String,
                          let chat = data["chat"] as? String else { continue }
                    self.ref = doc.reference; self.offer = offer; self.peer = peer; self.chat = chat
                    self.name = peer; self.status = "Входящий аудиозвонок"; self.incoming = true; self.active = true
                    self.loadProfile(peer: peer)
                    self.watch(); self.timeout(seconds: max(0, 30 - Date().timeIntervalSince(created.dateValue())))
                    break
                }
            }
    }

    func call(chat: String, peer: String, name: String) {
        guard !active, Auth.auth().currentUser != nil else { return }
        self.chat = chat; self.peer = peer; self.name = name; offer = nil
        loadProfile(peer: peer)
        ref = db.collection("calls").document(); status = "Вызов…"; active = true; incoming = false
        timeout(seconds: 30); start()
    }

    private func loadProfile(peer: String) {
        avatar = nil
        db.collection("users").document(peer).getDocument { [weak self] snapshot, _ in
            guard let self, self.peer == peer else { return }
            let data = snapshot?.data()
            self.name = data?["name"] as? String ?? self.name
            guard let version = data?["avatarVersion"] as? Int64 else { return }
            self.db.collection("avatars").document(peer).getDocument { [weak self] snapshot, _ in
                guard let self, self.active, self.peer == peer, let data = snapshot?.data(),
                      data["version"] as? Int64 == version, let image = data["data"] as? Data else { return }
                self.avatar = UIImage(data: image)
            }
        }
    }

    func start() {
        incoming = false
        status = "Соединение…"
        AVAudioSession.sharedInstance().requestRecordPermission { [weak self] allowed in
            DispatchQueue.main.async {
                guard let self, self.active else { return }
                guard allowed else { self.end(); return }
                do {
                    try AVAudioSession.sharedInstance().setCategory(.playAndRecord, mode: .voiceChat, options: [.allowBluetooth])
                    try AVAudioSession.sharedInstance().setActive(true)
                } catch { self.end(); return }
                Task {
                    if let response = await self.worker("ice", fields: ["chatId": self.chat]),
                       let servers = response["iceServers"] as? [[String: Any]], !servers.isEmpty {
                        self.iceServers = servers
                    }
                    if self.active { self.loadEngine() }
                }
            }
        }
    }

    private func loadEngine() {
        let config = WKWebViewConfiguration()
        config.allowsInlineMediaPlayback = true
        config.mediaTypesRequiringUserActionForPlayback = []
        config.userContentController.add(self, name: "call")
        let web = WKWebView(frame: .zero, configuration: config)
        web.navigationDelegate = self; web.uiDelegate = self; self.web = web
        guard let scene = UIApplication.shared.connectedScenes.compactMap({ $0 as? UIWindowScene }).first,
              let window = scene.windows.first(where: { $0.isKeyWindow }) else { end(); return }
        web.frame = CGRect(x: -2, y: -2, width: 1, height: 1)
        window.addSubview(web)
        guard let url = Bundle.main.url(forResource: "call", withExtension: "html"), let html = try? String(contentsOf: url, encoding: .utf8) else { end(); return }
        web.loadHTMLString(html, baseURL: URL(string: "https://calls.invalid/"))
    }

    func webView(_ webView: WKWebView, requestMediaCapturePermissionFor origin: WKSecurityOrigin, initiatedByFrame frame: WKFrameInfo, type: WKMediaCaptureType, decisionHandler: @escaping (WKPermissionDecision) -> Void) {
        NSLog("Ghostlink call: capture permission host=%@ type=%ld", origin.host, type.rawValue)
        decisionHandler(origin.host == "calls.invalid" && type == .microphone ? .grant : .deny)
    }
    func webView(_ webView: WKWebView, didFinish navigation: WKNavigation!) {
        let value = offer.map { json($0) } ?? "null"
        guard let data = try? JSONSerialization.data(withJSONObject: iceServers),
              let servers = String(data: data, encoding: .utf8) else { end(); return }
        NSLog("Ghostlink call: engine loaded")
        webView.evaluateJavaScript("void start(\(value),\(servers))") { _, error in
            if let error { NSLog("Ghostlink call: JavaScript error %@", error.localizedDescription) }
        }
    }
    private func json(_ value: String) -> String {
        let data = try! JSONSerialization.data(withJSONObject: [value])
        return String(data: data, encoding: .utf8)!.dropFirst().dropLast().description
    }
    func userContentController(_ userContentController: WKUserContentController, didReceive message: WKScriptMessage) {
        guard active, let data = message.body as? [String: String] else { return }
        if let state = data["state"] {
            NSLog("Ghostlink call: state %@", state)
            if state.hasPrefix("error:") { status = "Ошибка соединения"; return }
            if state == "microphone-ready" && muted { web?.evaluateJavaScript("mute(true)") }
            if state == "connected" { status = "Разговор"; expiry?.cancel() }
            if state == "failed" { end() }
        }
        guard let sdp = data["description"], let ref, let uid = Auth.auth().currentUser?.uid else { return }
        if offer == nil {
            ref.setData(["chat": chat, "caller": uid, "callee": peer, "created": FieldValue.serverTimestamp(), "state": "ringing", "offer": sdp]) { [weak self] error in
                guard let self else { return }
                if error != nil { self.end(); return }
                if !self.active { ref.delete(); return }
                self.watch()
                Task { _ = await self.worker("push", fields: ["chatId": self.chat, "callId": ref.documentID]) }
            }
        } else {
            ref.updateData(["state": "accepted", "device": device, "answer": sdp]) { [weak self] error in if error != nil { self?.end(signal: false) } }
        }
    }
    private func watch() {
        listener?.remove()
        listener = ref?.addSnapshotListener(includeMetadataChanges: true) { [weak self] snap, error in
            guard let self, self.active else { return }
            guard error == nil, let snap else { self.end(signal: false); return }
            if snap.metadata.isFromCache || snap.metadata.hasPendingWrites { return }
            guard snap.exists, let data = snap.data() else { self.end(signal: false); return }
            if data["state"] as? String == "accepted", !self.accepted {
                if self.offer != nil && data["device"] as? String != self.device { self.end(signal: false); return }
                self.accepted = true; self.status = "Соединение…"; self.timeout(seconds: 25)
                if self.offer == nil, let answer = data["answer"] as? String { self.web?.evaluateJavaScript("answer(\(self.json(answer)))") }
            }
        }
    }
    private func worker(_ route: String, fields: [String: String]) async -> [String: Any]? {
        guard let user = Auth.auth().currentUser,
              let token = try? await user.getIDToken(),
              let url = URL(string: "https://ghostlink.rangervalera.workers.dev/calls/\(route)"),
              let body = try? JSONSerialization.data(withJSONObject: fields) else { return nil }
        var request = URLRequest(url: url, timeoutInterval: 4)
        request.httpMethod = "POST"
        request.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        request.httpBody = body
        guard let (data, response) = try? await URLSession.shared.data(for: request),
              let http = response as? HTTPURLResponse, (200..<300).contains(http.statusCode),
              let result = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else { return nil }
        return result
    }
    private func timeout(seconds: TimeInterval) {
        expiry?.cancel()
        expiry = Task { [weak self] in
            try? await Task.sleep(nanoseconds: UInt64(max(0, seconds) * 1_000_000_000))
            if !Task.isCancelled { self?.end() }
        }
    }
    func toggleMute() { muted.toggle(); web?.evaluateJavaScript("mute(\(muted))") }
    func speaker() { try? AVAudioSession.sharedInstance().overrideOutputAudioPort(.speaker) }
    func end(signal: Bool = true) {
        guard active else { return }
        active = false; expiry?.cancel(); listener?.remove(); listener = nil
        web?.configuration.userContentController.removeScriptMessageHandler(forName: "call"); web?.removeFromSuperview(); web = nil
        if signal, let ref {
            db.runTransaction({ transaction, _ in
                guard let doc = try? transaction.getDocument(ref), doc.exists else { return nil }
                let data = doc.data()
                if self.offer == nil || data?["state"] as? String == "ringing" || data?["device"] as? String == self.device { transaction.deleteDocument(ref) }
                return nil
            }) { _, _ in }
        }
        ref = nil; offer = nil; accepted = false; muted = false; avatar = nil
        try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
    }
}
