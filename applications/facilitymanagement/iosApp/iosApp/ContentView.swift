import CoreNFC
import AVFoundation
import PhotosUI
import Vision
import VisionKit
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
        MainViewControllerKt.MainViewController(
            actions: actions, scanner: context.coordinator.scanner, photos: context.coordinator.photos, nfc: context.coordinator.nfc)
    }

    func makeCoordinator() -> NativeBridges { NativeBridges() }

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

// Keep the scanner delegate alive for the lifetime of the Compose host.
// MARK: - Native features Compose asks for
//
// Kotlin calls these on the main thread. The classes are @MainActor (UIKit and VisionKit are main-actor
// APIs); `@preconcurrency` lets them satisfy the non-isolated Kotlin protocols and checks the thread at run time.

/// Kept alive for the lifetime of the Compose host.
@MainActor
private final class KeyTagReader: NSObject, IosNfcReader, NFCTagReaderSessionDelegate {
    private var session: NFCTagReaderSession?
    private var reply: NfcReply?

    func start(reply: NfcReply) {
        stop()
        guard NFCTagReaderSession.readingAvailable,
              let reader = NFCTagReaderSession(pollingOption: [.iso14443, .iso15693], delegate: self, queue: .main) else {
            reply.finish(id: nil, message: "NFC is unavailable on this device.")
            return
        }
        self.reply = reply
        session = reader
        reader.alertMessage = "Hold your iPhone near the key tag."
        reader.begin()
    }

    func stop() {
        let reader = session
        session = nil
        reply = nil
        reader?.invalidate()
    }

    func tagReaderSessionDidBecomeActive(_ session: NFCTagReaderSession) {}

    func tagReaderSession(_ session: NFCTagReaderSession, didInvalidateWithError error: Error) {
        guard self.session === session else { return }
        let callback = reply
        self.session = nil
        reply = nil
        let cancelled = (error as? NFCReaderError)?.code == .readerSessionInvalidationErrorUserCanceled
        callback?.finish(id: nil, message: cancelled ? nil : error.localizedDescription)
    }

    func tagReaderSession(_ session: NFCTagReaderSession, didDetect tags: [NFCTag]) {
        guard self.session === session else { return }
        guard tags.count == 1, let tag = tags.first else {
            session.alertMessage = "Hold only one tag near your iPhone."
            session.restartPolling()
            return
        }
        let id: Data
        switch tag {
        case .miFare(let t): id = t.identifier
        case .iso7816(let t): id = t.identifier
        case .iso15693(let t): id = t.identifier
        case .feliCa(let t): id = t.currentIDm
        @unknown default:
            session.invalidate(errorMessage: "Unsupported tag.")
            return
        }
        let callback = reply
        stop()
        callback?.finish(id: id.map { String(format: "%02X", $0) }.joined(), message: nil)
    }
}

private final class NativeBridges {
    let nfc = KeyTagReader()
    let scanner = SupplyScanner()
    let photos = ChatPhotoPicker()
}

/// Barcode scanning for Supplies.
/// - iPhone: live camera (VisionKit DataScanner).
/// - No camera (Simulator, old devices): pick a photo of the barcode; Vision reads it.
/// - Neither works: Compose shows the manual-entry dialog.
@MainActor
private final class SupplyScanner: NSObject, @preconcurrency IosBarcodeScanner {
    private var delegate: NSObject?
    private let photoScanner = BarcodePhotoScanner()

    func scan(reply: BarcodeReply) {
        guard let host = topViewController() else {
            reply.complete(code: nil)
            return
        }
        if #available(iOS 16.0, *), DataScannerViewController.isSupported {
            Task { await scanWithCamera(host: host, reply: reply) }
        } else {
            photoScanner.start(on: host, reply: reply)
        }
    }

    @available(iOS 16.0, *)
    private func scanWithCamera(host: UIViewController, reply: BarcodeReply) async {
        guard await AVCaptureDevice.requestAccess(for: .video) else {
            reply.cancel()
            showCameraDenied(on: host)
            return
        }
        guard DataScannerViewController.isAvailable, host.presentedViewController == nil else {
            reply.complete(code: nil)
            return
        }
        let camera = DataScannerViewController(recognizedDataTypes: [.barcode()], isHighlightingEnabled: true)
        let handler = SupplyScanDelegate(reply: reply)
        delegate = handler
        camera.delegate = handler
        camera.navigationItem.title = "Scan supply barcode"
        camera.navigationItem.leftBarButtonItem = UIBarButtonItem(
            barButtonSystemItem: .cancel, target: handler, action: #selector(SupplyScanDelegate.cancel))
        let navigation = UINavigationController(rootViewController: camera)
        handler.camera = camera
        host.present(navigation, animated: true) {
            do { try camera.startScanning() } catch { handler.finish(nil) }
        }
    }

    /// Camera access was turned off for WeClean: explain and offer the Settings app.
    private func showCameraDenied(on host: UIViewController) {
        let alert = UIAlertController(
            title: "Camera access is off",
            message: "Allow camera access for WeClean in Settings to scan barcodes.",
            preferredStyle: .alert)
        alert.addAction(UIAlertAction(title: "Cancel", style: .cancel))
        alert.addAction(UIAlertAction(title: "Open Settings", style: .default) { _ in
            if let url = URL(string: UIApplication.openSettingsURLString) { UIApplication.shared.open(url) }
        })
        host.present(alert, animated: true)
    }
}

@available(iOS 16.0, *)
@MainActor
private final class SupplyScanDelegate: NSObject, DataScannerViewControllerDelegate {
    weak var camera: DataScannerViewController?
    private var reply: BarcodeReply?
    init(reply: BarcodeReply) { self.reply = reply }

    @objc func cancel() {
        reply = nil
        camera?.stopScanning()
        camera?.navigationController?.dismiss(animated: true)
    }

    func finish(_ code: String?) {
        guard let reply else { return }
        self.reply = nil
        camera?.stopScanning()
        camera?.navigationController?.dismiss(animated: true) { reply.complete(code: code) }
    }

    func dataScanner(_ dataScanner: DataScannerViewController, didAdd addedItems: [RecognizedItem],
                     allItems: [RecognizedItem]) {
        for case let .barcode(item) in addedItems {
            if let value = item.payloadStringValue, !value.isEmpty {
                finish(value)
                return
            }
        }
    }

    func dataScanner(_ dataScanner: DataScannerViewController,
                     becameUnavailableWithError error: DataScannerViewController.ScanningUnavailable) {
        finish(nil)
    }
}

/// Reads a barcode from a photo (used where there is no live camera, e.g. the iOS Simulator).
@MainActor
private final class BarcodePhotoScanner: NSObject, PHPickerViewControllerDelegate {
    private var reply: BarcodeReply?

    func start(on host: UIViewController, reply: BarcodeReply) {
        guard self.reply == nil else {
            reply.cancel()
            return
        }
        self.reply = reply
        host.present(singleImagePicker(delegate: self), animated: true)
    }

    func picker(_ picker: PHPickerViewController, didFinishPicking results: [PHPickerResult]) {
        picker.dismiss(animated: true)
        guard let provider = results.first?.itemProvider else {
            let pending = reply
            reply = nil
            pending?.cancel()
            return
        }
        let fileName = provider.suggestedName
        Task {
            let image = await loadImage(from: provider)
            var code = image.flatMap(Self.detectBarcode(in:))
            #if targetEnvironment(simulator)
            // Vision often can't run its barcode model in the Simulator. The demo images are named
            // "…_<barcode>.png", so read the code from the name there. Real iPhones always use Vision.
            if code == nil { code = fileName.flatMap(Self.barcodeInFileName) }
            #endif
            finish(code)
        }
    }

    private func finish(_ code: String?) {
        let pending = reply
        reply = nil
        if let code { pending?.complete(code: code) } else { pending?.noBarcodeInPhoto() }
    }

    nonisolated private static func detectBarcode(in image: UIImage) -> String? {
        guard let cgImage = image.cgImage else { return nil }
        let request = VNDetectBarcodesRequest()
        #if targetEnvironment(simulator)
        request.usesCPUOnly = true // the Simulator has no Neural Engine
        #endif
        try? VNImageRequestHandler(cgImage: cgImage, options: [:]).perform([request])
        return request.results?.compactMap(\.payloadStringValue).first { !$0.isEmpty }
    }

    /// The last run of 8–14 digits in a file name, e.g. "01_PRD-7702_6430012345679" → "6430012345679".
    nonisolated private static func barcodeInFileName(_ name: String) -> String? {
        name.split(whereSeparator: { !$0.isNumber })
            .map(String.init)
            .last { (8...14).contains($0.count) }
    }
}

/// Chat photos: PHPicker for the gallery (no permission needed), UIImagePickerController for the camera.
@MainActor
private final class ChatPhotoPicker: NSObject, @preconcurrency IosPhotoPicker, PHPickerViewControllerDelegate,
    UIImagePickerControllerDelegate, UINavigationControllerDelegate {
    private var reply: PhotoReply?

    func pick(camera: Bool, reply: PhotoReply) {
        guard self.reply == nil, let host = topViewController() else {
            reply.complete(jpeg: nil)
            return
        }
        self.reply = reply
        if camera {
            guard UIImagePickerController.isSourceTypeAvailable(.camera) else {
                finish(nil)
                return
            }
            let picker = UIImagePickerController()
            picker.sourceType = .camera
            picker.delegate = self
            host.present(picker, animated: true)
        } else {
            host.present(singleImagePicker(delegate: self), animated: true)
        }
    }

    func picker(_ picker: PHPickerViewController, didFinishPicking results: [PHPickerResult]) {
        picker.dismiss(animated: true)
        guard let provider = results.first?.itemProvider else {
            cancel()
            return
        }
        Task {
            let image = await loadImage(from: provider)
            finish(image.flatMap(Self.jpeg))
        }
    }

    func imagePickerController(_ picker: UIImagePickerController,
                               didFinishPickingMediaWithInfo info: [UIImagePickerController.InfoKey: Any]) {
        picker.dismiss(animated: true)
        finish((info[.originalImage] as? UIImage).flatMap(Self.jpeg))
    }

    func imagePickerControllerDidCancel(_ picker: UIImagePickerController) {
        picker.dismiss(animated: true)
        cancel()
    }

    private func finish(_ data: Data?) {
        let pending = reply
        reply = nil
        pending?.complete(jpeg: data)
    }

    private func cancel() {
        let pending = reply
        reply = nil
        pending?.cancel()
    }

    /// Upright, at most 1600 px, JPEG 80 %. Redrawing drops EXIF metadata such as the GPS location.
    nonisolated private static func jpeg(_ image: UIImage) -> Data? {
        let maxSide: CGFloat = 1600
        let scale = min(1, maxSide / max(image.size.width, image.size.height))
        let size = CGSize(width: image.size.width * scale, height: image.size.height * scale)
        let format = UIGraphicsImageRendererFormat.default()
        format.scale = 1
        let resized = UIGraphicsImageRenderer(size: size, format: format).image { _ in
            image.draw(in: CGRect(origin: .zero, size: size))
        }
        return resized.jpegData(compressionQuality: 0.8)
    }
}

// MARK: - Helpers

/// The view controller on top, so sheets open above anything already presented.
@MainActor
private func topViewController() -> UIViewController? {
    let scene = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
        .first { $0.activationState == .foregroundActive }
    var top = scene?.windows.first { $0.isKeyWindow }?.rootViewController
    while let presented = top?.presentedViewController { top = presented }
    return top
}

@MainActor
private func singleImagePicker(delegate: PHPickerViewControllerDelegate) -> PHPickerViewController {
    var config = PHPickerConfiguration()
    config.filter = .images
    config.selectionLimit = 1
    let picker = PHPickerViewController(configuration: config)
    picker.delegate = delegate
    return picker
}

/// Loads the picked photo; nil if it isn't an image.
@MainActor
private func loadImage(from provider: NSItemProvider) async -> UIImage? {
    guard provider.canLoadObject(ofClass: UIImage.self) else { return nil }
    return await withCheckedContinuation { continuation in
        provider.loadObject(ofClass: UIImage.self) { object, _ in
            continuation.resume(returning: object as? UIImage)
        }
    }
}
