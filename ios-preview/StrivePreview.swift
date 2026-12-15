import SwiftUI
import WebKit

@main
struct StrivePreview: App {
    var body: some Scene {
        WindowGroup {
            ZStack {
                Color.black.ignoresSafeArea()
                if let index = Bundle.main.url(forResource: "index", withExtension: "html", subdirectory: "web") {
                    LocalPreview(index: index).ignoresSafeArea()
                } else {
                    Text("Berkas pratinjau tidak ditemukan.").foregroundStyle(.white)
                }
            }
        }
    }
}

private struct LocalPreview: UIViewRepresentable {
    let index: URL

    func makeCoordinator() -> Coordinator {
        Coordinator()
    }

    func makeUIView(context: Context) -> WKWebView {
        let config = WKWebViewConfiguration()
        config.websiteDataStore = .nonPersistent()
        let view = WKWebView(frame: .zero, configuration: config)
        view.isOpaque = false
        view.backgroundColor = .black
        view.scrollView.contentInsetAdjustmentBehavior = .never
        view.scrollView.bounces = false
        view.navigationDelegate = context.coordinator
        view.loadFileURL(index, allowingReadAccessTo: index.deletingLastPathComponent())
        return view
    }

    func updateUIView(_ webView: WKWebView, context: Context) {}

    final class Coordinator: NSObject, WKNavigationDelegate {
        func webView(_ webView: WKWebView, decidePolicyFor action: WKNavigationAction,
                     decisionHandler: @escaping (WKNavigationActionPolicy) -> Void) {
            guard let url = action.request.url, url.isFileURL else {
                decisionHandler(.cancel)
                return
            }
            if url.pathExtension == "txt" {
                decisionHandler(.cancel)
                guard let text = try? String(contentsOf: url, encoding: .utf8),
                      let controller = webView.window?.rootViewController else { return }
                let dialog = UIAlertController(title: url.lastPathComponent, message: text, preferredStyle: .alert)
                dialog.addAction(UIAlertAction(title: "Tutup", style: .default))
                controller.present(dialog, animated: true)
                return
            }
            decisionHandler(url.lastPathComponent == "index.html" ? .allow : .cancel)
        }
    }
}
