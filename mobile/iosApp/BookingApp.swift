import BookingKit
import SwiftUI

@main
struct BookingApp: App {
    var body: some Scene {
        WindowGroup {
            BookingView()
                .ignoresSafeArea()
        }
    }
}

private struct BookingView: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController {
        #if DEBUG
        let allowHttp = true
        #else
        let allowHttp = false
        #endif
        return MainViewControllerKt.MainViewController(allowHttp: allowHttp, makeTabs: { rooms, requests in
            let tabs = BookingTabs()
            tabs.items = [
                UITabBarItem(title: "Помещения", image: UIImage(systemName: "building.2"), tag: 0),
                UITabBarItem(title: "Заявки", image: UIImage(systemName: "calendar"), tag: 1)
            ]
            tabs.tintColor = accent
            tabs.choose = { index in
                if index == 0 { _ = rooms() } else { _ = requests() }
            }
            tabs.delegate = tabs
            return tabs
        }) { symbol, label, action in
            var config: UIButton.Configuration
            if #available(iOS 26.0, *) {
                config = .glass()
            } else {
                config = .tinted()
            }
            config.image = UIImage(systemName: symbol)
            config.cornerStyle = .capsule
            config.baseForegroundColor = accent
            let button = UIButton(configuration: config, primaryAction: UIAction { _ in
                _ = action()
            })
            button.accessibilityLabel = label
            return button
        }
    }

    func updateUIViewController(_ controller: UIViewController, context: Context) {}
}

private let accent = UIColor { traits in
    traits.userInterfaceStyle == .dark
        ? UIColor(red: 0.52, green: 0.87, blue: 0.75, alpha: 1)
        : UIColor(red: 0.03, green: 0.39, blue: 0.31, alpha: 1)
}

private final class BookingTabs: UITabBar, UITabBarDelegate {
    var choose: ((Int) -> Void)?
    func tabBar(_ tabBar: UITabBar, didSelect item: UITabBarItem) {
        choose?(item.tag)
    }
}
