import SwiftUI
import SharedUI
import MSAL

struct ContentView: View {
    @StateObject private var session = IOSSession()

    var body: some View {
        Group {
            if session.signedIn {
                ComposeView(actions: session).ignoresSafeArea()
            } else {
                VStack(spacing: 16) {
                    Text("Welcome").font(.title)
                    Button("Sign In", action: session.signIn)
                        .buttonStyle(.borderedProminent)
                        .disabled(session.busy)
                    if session.busy { ProgressView() }
                }
            }
        }
        .alert("WeClean", isPresented: Binding(get: { session.message != nil },
                                               set: { if !$0 { session.message = nil } })) {
            Button("OK") { session.message = nil }
        } message: { Text(session.message ?? "") }
        .onOpenURL { url in
            _ = MSALPublicClientApplication.handleMSALResponse(url, sourceApplication: nil)
        }
    }
}

private struct ComposeView: UIViewControllerRepresentable {
    let actions: IosAccountActions

    func makeUIViewController(context: Context) -> UIViewController {
        MainViewControllerKt.MainViewController(actions: actions)
    }

    func updateUIViewController(_ controller: UIViewController, context: Context) {}
}

private final class IOSSession: NSObject, ObservableObject, IosAccountActions {
    @Published private(set) var signedIn = false
    @Published private(set) var busy = false
    @Published var message: String?
    private var client: MSALPublicClientApplication?
    private var account: MSALAccount?
    private let clientID = "44ad9fe1-3799-4927-ad19-1ec1827650dc"
    private var scopes: [String] {
        let api = MainViewControllerKt.backendScope()
        // MSAL includes the OIDC sign-in scopes. Request the backend permission when configured.
        return api.isEmpty ? [] : [api]
    }

    override init() {
        super.init()
        do {
            let authority = try MSALCIAMAuthority(url: URL(string: "https://sivus.ciamlogin.com/sivus.onmicrosoft.com/")!)
            let config = MSALPublicClientApplicationConfig(clientId: clientID, redirectUri: nil, authority: authority)
            config.knownAuthorities = [authority]
            let app = try MSALPublicClientApplication(configuration: config)
            client = app
            if let last = UserDefaults.standard.string(forKey: "WeCleanAccount"),
               let cached = try? app.account(forIdentifier: last) {
                busy = true
                let params = MSALSilentTokenParameters(scopes: scopes, account: cached)
                app.acquireTokenSilent(with: params) { result, _ in
                    DispatchQueue.main.async {
                        self.busy = false
                        if let result { self.open(result.account) }
                    }
                }
            }
        } catch { message = "Could not initialize sign-in. Check the iOS app registration." }
    }

    func signIn() {
        guard let app = client, !busy,
              let scene = UIApplication.shared.connectedScenes.compactMap({ $0 as? UIWindowScene })
                .first(where: { $0.activationState == .foregroundActive }),
              let presenter = scene.windows.first(where: { $0.isKeyWindow })?.rootViewController else { return }
        busy = true
        let web = MSALWebviewParameters(authPresentationViewController: presenter)
        let params = MSALInteractiveTokenParameters(scopes: scopes, webviewParameters: web)
        params.promptType = .selectAccount
        app.acquireToken(with: params) { result, error in
            DispatchQueue.main.async {
                self.busy = false
                if let result { self.open(result.account) }
                else if let error { self.message = error.localizedDescription }
            }
        }
    }

    private func open(_ identity: MSALAccount) {
        let identifier: String? = identity.identifier
        guard let id = identifier else { message = "Missing account identifier."; return }
        account = identity
        UserDefaults.standard.set(id, forKey: "WeCleanAccount")
        MainViewControllerKt.startIosSession(id: id, name: identity.username ?? "", actions: self)
        signedIn = true
    }

    func acquire(scope: String, reply: IosTokenReply) {
        DispatchQueue.main.async {
            guard let app = self.client, let identity = self.account else {
                reply.complete(token: nil)
                return
            }
            let params = MSALSilentTokenParameters(scopes: [scope], account: identity)
            app.acquireTokenSilent(with: params) { result, _ in
                reply.complete(token: result?.accessToken)
            }
        }
    }

    func signOut() {
        guard let app = client, let identity = account else { return }
        do {
            try app.remove(identity)
            MainViewControllerKt.endIosSession()
            UserDefaults.standard.removeObject(forKey: "WeCleanAccount")
            account = nil
            signedIn = false
        } catch { message = "Sign-out failed. Please try again." }
    }
}
