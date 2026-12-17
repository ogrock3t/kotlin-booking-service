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
        let controller = MainViewControllerKt.MainViewController(allowHttp: allowHttp, makeTabs: { rooms, requests, profile in
            let tabs = BookingTabs()
            tabs.items = [
                UITabBarItem(title: "Помещения", image: UIImage(systemName: "building.2"), tag: 0),
                UITabBarItem(title: "Заявки", image: UIImage(systemName: "calendar"), tag: 1),
                UITabBarItem(title: "Профиль", image: UIImage(systemName: "person.crop.circle"), tag: 2)
            ]
            tabs.tintColor = accent
            tabs.backgroundColor = bookingBackground
            tabs.isOpaque = false
            tabs.clipsToBounds = true
            let appearance = UITabBarAppearance()
            appearance.configureWithTransparentBackground()
            appearance.backgroundColor = bookingBackground
            appearance.backgroundEffect = nil
            appearance.shadowColor = .clear
            tabs.standardAppearance = appearance
            tabs.scrollEdgeAppearance = appearance
            tabs.choose = { index in
                if index == 0 { _ = rooms() } else if index == 1 { _ = requests() } else { _ = profile() }
            }
            tabs.delegate = tabs
            return tabs
        }, makeButton: { symbol, label, action in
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
            button.tintColor = accent
            button.accessibilityLabel = label
            return button
        }, showDate: { value, minimum, select in
            let picker = BookingDatePicker(value: value, minimum: minimum) { _ = select($0) }
            return present(picker, height: 480)
        }, showTime: { value, minimum, select in
            let picker = BookingDatePicker(value: value, minimumMinute: Int(minimum)) { _ = select($0) }
            return present(picker, height: 340)
        }, native: NativeComponents(), showEquipment: { options, selected, apply, close in
            let picker = BookingEquipment(options: options, selected: selected,
                apply: { _ = apply($0) }, close: { _ = close() })
            return present(picker, height: 480)
        })
        controller.view.backgroundColor = bookingBackground
        controller.view.tintColor = accent
        return controller
    }

    func updateUIViewController(_ controller: UIViewController, context: Context) {}
}

let accent = UIColor { traits in
    traits.userInterfaceStyle == .dark
        ? UIColor(red: 0.52, green: 0.87, blue: 0.75, alpha: 1)
        : UIColor(red: 0.03, green: 0.39, blue: 0.31, alpha: 1)
}

let bookingBackground = UIColor { traits in
    traits.userInterfaceStyle == .dark
        ? UIColor(red: 16 / 255, green: 23 / 255, blue: 20 / 255, alpha: 1)
        : UIColor(red: 243 / 255, green: 246 / 255, blue: 244 / 255, alpha: 1)
}

private final class BookingTabs: UITabBar, UITabBarDelegate {
    var choose: ((Int) -> Void)?
    func tabBar(_ tabBar: UITabBar, didSelect item: UITabBarItem) {
        choose?(item.tag)
    }
}


func present(_ content: UIViewController, height: CGFloat) -> UIViewController {
    let navigation = UINavigationController(rootViewController: content)
    navigation.view.tintColor = accent
    navigation.modalPresentationStyle = .pageSheet
    if let sheet = navigation.sheetPresentationController {
        if #available(iOS 16.0, *) {
            sheet.detents = [.custom { min(height, $0.maximumDetentValue) }, .large()]
        } else {
            sheet.detents = [.medium(), .large()]
        }
        sheet.prefersGrabberVisible = true
    }
    let presenter = topPresenter()
    presenter?.present(navigation, animated: true)
    return navigation
}

private final class BookingEquipment: UITableViewController, UIAdaptivePresentationControllerDelegate {
    private let options: [String]
    private var selected: Set<String>
    private let apply: ([String]) -> Void
    private let close: () -> Void
    private var finished = false

    init(options: [String], selected: [String], apply: @escaping ([String]) -> Void, close: @escaping () -> Void) {
        self.options = options
        self.selected = Set(selected)
        self.apply = apply
        self.close = close
        super.init(style: .insetGrouped)
        title = "Оснащение"
    }
    required init?(coder: NSCoder) { fatalError("init(coder:) has not been implemented") }
    override func viewDidLoad() {
        super.viewDidLoad()
        tableView.tintColor = accent
        navigationItem.leftBarButtonItem = UIBarButtonItem(title: "Отмена", style: .plain, target: self, action: #selector(cancel))
        navigationItem.rightBarButtonItem = UIBarButtonItem(title: "Применить", style: .done, target: self, action: #selector(done))
    }
    override func viewDidAppear(_ animated: Bool) {
        super.viewDidAppear(animated)
        navigationController?.presentationController?.delegate = self
    }
    override func numberOfSections(in tableView: UITableView) -> Int { 2 }
    override func tableView(_ tableView: UITableView, numberOfRowsInSection section: Int) -> Int {
        section == 0 ? options.count : 1
    }
    override func tableView(_ tableView: UITableView, titleForFooterInSection section: Int) -> String? {
        section == 0 ? "Покажем аудитории, где есть всё выбранное." : nil
    }
    override func tableView(_ tableView: UITableView, cellForRowAt indexPath: IndexPath) -> UITableViewCell {
        let cell = UITableViewCell(style: .default, reuseIdentifier: nil)
        cell.tintColor = accent
        if indexPath.section == 0 {
            let option = options[indexPath.row]
            cell.textLabel?.text = option
            let toggle = UISwitch()
            toggle.onTintColor = accent
            toggle.isOn = selected.contains(option)
            toggle.accessibilityLabel = option
            toggle.addAction(UIAction { [weak self, weak toggle] _ in
                guard let self, let toggle else { return }
                if toggle.isOn { self.selected.insert(option) } else { self.selected.remove(option) }
            }, for: .valueChanged)
            cell.accessoryView = toggle
        } else {
            cell.textLabel?.text = "Сбросить"
            cell.textLabel?.textColor = accent
        }
        return cell
    }
    override func tableView(_ tableView: UITableView, didSelectRowAt indexPath: IndexPath) {
        if indexPath.section == 1 { selected.removeAll() }
        else {
            let option = options[indexPath.row]
            if selected.contains(option) { selected.remove(option) } else { selected.insert(option) }
        }
        tableView.reloadData()
    }
    @objc private func done() {
        guard !finished else { return }; finished = true
        let result = options.filter { selected.contains($0) }
        dismiss(animated: true) { self.apply(result) }
    }
    @objc private func cancel() {
        guard !finished else { return }; finished = true
        dismiss(animated: true, completion: close)
    }
    func presentationControllerDidDismiss(_ presentationController: UIPresentationController) {
        if !finished { finished = true; close() }
    }
}

private final class BookingDatePicker: UIViewController, UIAdaptivePresentationControllerDelegate {
    private let picker = UIDatePicker()
    private let select: (String) -> Void
    private let format: DateFormatter
    private var finished = false

    init(value: String, minimum: String, select: @escaping (String) -> Void) {
        self.select = select
        self.format = Self.formatter("yyyy-MM-dd")
        super.init(nibName: nil, bundle: nil)
        title = "Выберите дату"
        picker.datePickerMode = .date
        picker.preferredDatePickerStyle = .inline
        picker.minimumDate = format.date(from: minimum)
        picker.date = max(format.date(from: value) ?? Date(), picker.minimumDate ?? Date())
    }
    init(value: String, minimumMinute: Int, select: @escaping (String) -> Void) {
        self.select = select
        self.format = Self.formatter("HH:mm")
        super.init(nibName: nil, bundle: nil)
        title = "Выберите время"
        picker.datePickerMode = .time
        picker.preferredDatePickerStyle = .wheels
        picker.minuteInterval = 1
        let minimum = String(format: "%02d:%02d", minimumMinute / 60, minimumMinute % 60)
        picker.minimumDate = format.date(from: minimum)
        picker.maximumDate = format.date(from: "23:59")
        picker.date = min(max(format.date(from: value) ?? picker.minimumDate!, picker.minimumDate!), picker.maximumDate!)
    }
    required init?(coder: NSCoder) { fatalError("init(coder:) has not been implemented") }
    private static func formatter(_ pattern: String) -> DateFormatter {
        let format = DateFormatter()
        format.locale = Locale(identifier: "en_US_POSIX")
        format.timeZone = TimeZone(identifier: "Europe/Moscow")
        format.dateFormat = pattern
        return format
    }
    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = .systemBackground
        view.tintColor = accent
        picker.tintColor = accent
        picker.locale = Locale(identifier: "ru_RU")
        picker.timeZone = TimeZone(identifier: "Europe/Moscow")
        picker.translatesAutoresizingMaskIntoConstraints = false
        view.addSubview(picker)
        NSLayoutConstraint.activate([
            picker.leadingAnchor.constraint(equalTo: view.layoutMarginsGuide.leadingAnchor),
            picker.trailingAnchor.constraint(equalTo: view.layoutMarginsGuide.trailingAnchor),
            picker.topAnchor.constraint(equalTo: view.safeAreaLayoutGuide.topAnchor, constant: 12)
        ])
        navigationItem.leftBarButtonItem = UIBarButtonItem(title: "Отмена", style: .plain, target: self, action: #selector(cancel))
        navigationItem.rightBarButtonItem = UIBarButtonItem(title: "Готово", style: .done, target: self, action: #selector(done))
    }
    override func viewDidAppear(_ animated: Bool) {
        super.viewDidAppear(animated)
        navigationController?.presentationController?.delegate = self
    }
    @objc private func done() {
        guard !finished else { return }; finished = true
        // The current minute can expire while the wheel is open.
        let result = format.string(from: picker.date)
        dismiss(animated: true) { self.select(result) }
    }
    @objc private func cancel() {
        guard !finished else { return }; finished = true
        dismiss(animated: true) { self.select("") }
    }
    func presentationControllerDidDismiss(_ presentationController: UIPresentationController) {
        if !finished { finished = true; select("") }
    }
}

func topPresenter() -> UIViewController? {
    let scene = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
        .first { $0.activationState == .foregroundActive }
    var presenter = scene?.windows.first(where: { $0.isKeyWindow })?.rootViewController
    while let next = presenter?.presentedViewController { presenter = next }
    presenter?.view.endEditing(true)
    return presenter
}
