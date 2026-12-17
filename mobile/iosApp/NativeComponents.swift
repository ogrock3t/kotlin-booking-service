import BookingKit
import UIKit

final class NativeComponents: NSObject, IosNativeFactory {
    func action(title: String, style: String, click: @escaping () -> Void) -> UIButton {
        if style == "row" { return BookingValueButton(title: title, click: click) }
        let primary = style == "primary" || style == "selectedDay"
        let tinted = style == "secondary" || style == "activeFilter"
        var config: UIButton.Configuration = primary ? .filled() : tinted ? .tinted() : .plain()
        config.title = title
        config.cornerStyle = style.contains("Day") || style == "day" ? .medium : .capsule
        config.baseBackgroundColor = accent
        config.baseForegroundColor = primary ? bookingBackground : style == "destructive" ? .systemRed : accent
        config.titleTextAttributesTransformer = UIConfigurationTextAttributesTransformer { incoming in
            var attributes = incoming
            attributes.font = UIFont.preferredFont(forTextStyle: primary ? .headline : .body)
            return attributes
        }
        if style == "filter" || style == "activeFilter" {
            config.image = UIImage(systemName: "chevron.down", withConfiguration: UIImage.SymbolConfiguration(textStyle: .caption1))
            config.imagePlacement = .trailing
            config.imagePadding = 6
        }
        let button = UIButton(configuration: config, primaryAction: UIAction { _ in _ = click() })
        button.tintColor = style == "destructive" ? .systemRed : accent
        button.titleLabel?.numberOfLines = style == "filter" || style == "activeFilter" ? 1 : 0
        button.titleLabel?.adjustsFontForContentSizeCategory = true
        button.configuration?.titleAlignment = .center
        return button
    }

    func actionWidth(title: String, style: String) -> Double {
        if style == "row" { return 0 }
        let button = action(title: title, style: style, click: {})
        return Double(ceil(button.sizeThatFits(CGSize(width: 10_000, height: 10_000)).width) + 2)
    }

    func updateAction(button: UIButton, title: String, enabled: Bool) {
        if let row = button as? BookingValueButton { row.update(title: title) }
        else { var config = button.configuration; config?.title = title; button.configuration = config }
        button.isEnabled = enabled
    }

    func field(value: String, label: String, kind: String, multiline: Bool, maximum: Int32,
               change: @escaping (String) -> Void, focus: @escaping (KotlinBoolean) -> Void) -> UIView {
        BookingInput(value: value, label: label, kind: kind, multiline: multiline,
                     maximum: Int(maximum), change: { change($0) }, focus: { focus(KotlinBoolean(bool: $0)) })
    }
    func updateField(view: UIView, value: String, enabled: Bool) {
        (view as? BookingInput)?.update(value: value, enabled: enabled)
    }

    func confirm(title: String, message: String, action: String, destructive: Bool, reason: Bool,
                 cancellable: Bool, result: @escaping (String?) -> Void) -> UIViewController {
        let alert = UIAlertController(title: title, message: message, preferredStyle: .alert)
        alert.view.tintColor = accent
        if reason {
            alert.addTextField { field in
                field.placeholder = "Причина (необязательно)"
                field.accessibilityLabel = "Причина (необязательно)"
                field.autocapitalizationType = .sentences
            }
        }
        let confirm = UIAlertAction(title: action, style: destructive ? .destructive : .default) { [weak alert] _ in
            let text = reason ? alert?.textFields?.first?.text?.trimmingCharacters(in: .whitespacesAndNewlines) ?? "" : ""
            _ = result(text)
        }
        if let field = alert.textFields?.first {
            field.addAction(UIAction { [weak field, weak confirm] _ in
                confirm?.isEnabled = (field?.text?.trimmingCharacters(in: .whitespacesAndNewlines).utf16.count ?? 0) <= 500
            }, for: .editingChanged)
        }
        alert.addAction(confirm)
        if cancellable { alert.addAction(UIAlertAction(title: "Отмена", style: .cancel) { _ in _ = result(nil) }) }
        if !destructive { alert.preferredAction = confirm }
        topPresenter()?.present(alert, animated: true)
        return alert
    }
    func seats(value: Int32, apply: @escaping (KotlinInt) -> Void, close: @escaping () -> Void) -> UIViewController {
        let picker = BookingSeats(value: Int(value), apply: { _ = apply(KotlinInt(int: Int32($0))) }, close: { _ = close() })
        return present(picker, height: 600)
    }
    func photos(urls: [String], index: Int32, close: @escaping () -> Void) -> UIViewController {
        let gallery = BookingPhotos(urls: urls, index: Int(index), close: { _ = close() })
        let navigation = UINavigationController(rootViewController: gallery)
        navigation.modalPresentationStyle = .fullScreen
        navigation.overrideUserInterfaceStyle = .dark
        navigation.view.tintColor = .white
        topPresenter()?.present(navigation, animated: true)
        return navigation
    }
    func server(value: String, save: @escaping (String) -> String?, close: @escaping () -> Void) -> UIViewController {
        present(BookingServer(value: value, save: save, close: { _ = close() }), height: 360)
    }
}

private final class BookingInput: UIView, UITextFieldDelegate, UITextViewDelegate {
    private var field: UITextField?
    private var textView: UITextView?
    private let focus: (Bool) -> Void
    private let change: (String) -> Void
    private let maximum: Int
    private let kind: String

    init(value: String, label: String, kind: String, multiline: Bool, maximum: Int, change: @escaping (String) -> Void, focus: @escaping (Bool) -> Void) {
        self.change = change; self.maximum = maximum; self.kind = kind; self.focus = focus
        super.init(frame: .zero)
        backgroundColor = bookingBackground
        let surface = UIView()
        surface.backgroundColor = .secondarySystemGroupedBackground
        surface.layer.cornerRadius = 12; surface.clipsToBounds = true
        surface.translatesAutoresizingMaskIntoConstraints = false; addSubview(surface)
        NSLayoutConstraint.activate([
            surface.leadingAnchor.constraint(equalTo: leadingAnchor), surface.trailingAnchor.constraint(equalTo: trailingAnchor),
            surface.topAnchor.constraint(equalTo: topAnchor), surface.bottomAnchor.constraint(equalTo: bottomAnchor)
        ])
        let input: UIView
        if multiline {
            let text = UITextView()
            text.text = value
            text.font = .preferredFont(forTextStyle: .body)
            text.adjustsFontForContentSizeCategory = true
            text.backgroundColor = .clear
            text.textContainerInset = UIEdgeInsets(top: 12, left: 8, bottom: 12, right: 8)
            text.accessibilityLabel = label
            text.delegate = self
            textView = text
            input = text
        } else {
            let text: UITextField = kind == "search" ? UISearchTextField() : UITextField()
            text.text = value; text.placeholder = label; text.accessibilityLabel = label
            text.font = .preferredFont(forTextStyle: .body)
            text.adjustsFontForContentSizeCategory = true
            text.isSecureTextEntry = kind == "password"
            text.textContentType = kind == "password" ? .password : label == "Логин" ? .username : nil
            text.autocapitalizationType = kind == "text" && label != "Логин" ? .sentences : .none
            text.autocorrectionType = .no
            text.keyboardType = kind == "number" ? .numberPad : kind == "url" ? .URL : .default
            text.returnKeyType = .done
            text.clearButtonMode = kind == "password" ? .never : .whileEditing
            text.delegate = self
            text.addAction(UIAction { [weak self, weak text] _ in self?.change(text?.text ?? "") }, for: .editingChanged)
            field = text
            input = text
        }
        input.tintColor = accent
        input.translatesAutoresizingMaskIntoConstraints = false
        surface.addSubview(input)
        let inset: CGFloat = multiline || kind == "search" ? 0 : 14
        NSLayoutConstraint.activate([
            input.leadingAnchor.constraint(equalTo: surface.leadingAnchor, constant: inset),
            input.trailingAnchor.constraint(equalTo: surface.trailingAnchor, constant: -inset),
            input.topAnchor.constraint(equalTo: surface.topAnchor), input.bottomAnchor.constraint(equalTo: surface.bottomAnchor)
        ])
        let toolbar = UIToolbar()
        toolbar.sizeToFit()
        toolbar.tintColor = accent
        toolbar.items = [UIBarButtonItem(systemItem: .flexibleSpace), UIBarButtonItem(title: "Готово", style: .done, target: self, action: #selector(done))]
        field?.inputAccessoryView = toolbar
        textView?.inputAccessoryView = toolbar
    }
    required init?(coder: NSCoder) { fatalError("init(coder:) has not been implemented") }
    func update(value: String, enabled: Bool) {
        if let field { if field.text != value { field.text = value }; field.isEnabled = enabled }
        if let textView { if textView.text != value { textView.text = value }; textView.isEditable = enabled }
        alpha = enabled ? 1 : 0.55
    }
    func textField(_ textField: UITextField, shouldChangeCharactersIn range: NSRange, replacementString string: String) -> Bool {
        let next = (textField.text as NSString? ?? "").replacingCharacters(in: range, with: string)
        return next.utf16.count <= maximum && (kind != "number" || next.allSatisfy { $0.isASCII && $0.isNumber })
    }
    func textFieldDidBeginEditing(_ textField: UITextField) { focus(true) }
    func textFieldDidEndEditing(_ textField: UITextField) { focus(false) }
    func textViewDidBeginEditing(_ textView: UITextView) { focus(true) }
    func textViewDidEndEditing(_ textView: UITextView) { focus(false) }
    func textFieldShouldReturn(_ textField: UITextField) -> Bool { textField.resignFirstResponder(); return true }
    func textView(_ textView: UITextView, shouldChangeTextIn range: NSRange, replacementText text: String) -> Bool {
        (textView.text as NSString? ?? "").replacingCharacters(in: range, with: text).utf16.count <= maximum
    }
    func textViewDidChange(_ textView: UITextView) { change(textView.text) }
    @objc private func done() { endEditing(true) }
}

private class BookingSheet: UITableViewController, UIAdaptivePresentationControllerDelegate {
    let close: () -> Void
    var finished = false
    init(close: @escaping () -> Void) { self.close = close; super.init(style: .insetGrouped) }
    required init?(coder: NSCoder) { fatalError("init(coder:) has not been implemented") }
    override func viewDidLoad() {
        super.viewDidLoad()
        tableView.keyboardDismissMode = .interactive
        tableView.tintColor = accent
        navigationItem.leftBarButtonItem = UIBarButtonItem(title: "Отмена", style: .plain, target: self, action: #selector(cancel))
    }
    override func viewDidAppear(_ animated: Bool) {
        super.viewDidAppear(animated)
        navigationController?.presentationController?.delegate = self
    }
    @objc private func cancel() {
        guard !finished else { return }; finished = true
        dismiss(animated: true, completion: close)
    }
    func finish() {
        guard !finished else { return }; finished = true
        dismiss(animated: true, completion: close)
    }
    func presentationControllerDidDismiss(_ presentationController: UIPresentationController) {
        if !finished { finished = true; close() }
    }
}

private final class BookingSeats: BookingSheet {
    private let field = UITextField()
    private let apply: (Int) -> Void
    private let sizes = [5, 10, 15, 20, 30, 40, 50, 60]
    private var count: Int? { field.text?.isEmpty == true ? 0 : Int(field.text ?? "").flatMap { (1...Int(Int32.max)).contains($0) ? $0 : nil } }
    init(value: Int, apply: @escaping (Int) -> Void, close: @escaping () -> Void) {
        self.apply = apply
        super.init(close: close)
        title = "Места"
        field.text = value == 0 ? "" : String(value)
    }
    required init?(coder: NSCoder) { fatalError("init(coder:) has not been implemented") }
    override func viewDidLoad() {
        super.viewDidLoad()
        field.placeholder = "Любое количество"; field.accessibilityLabel = "Минимум мест"
        field.keyboardType = .numberPad; field.font = .preferredFont(forTextStyle: .body)
        field.adjustsFontForContentSizeCategory = true
        field.addTarget(self, action: #selector(changed), for: .editingChanged)
        navigationItem.rightBarButtonItem = UIBarButtonItem(title: "Применить", style: .done, target: self, action: #selector(done))
    }
    override func numberOfSections(in tableView: UITableView) -> Int { 3 }
    override func tableView(_ tableView: UITableView, numberOfRowsInSection section: Int) -> Int { section == 1 ? sizes.count : 1 }
    override func tableView(_ tableView: UITableView, titleForFooterInSection section: Int) -> String? {
        section == 0 ? "Введите минимум мест или выберите число из списка. Пустое поле — любая вместимость." : nil
    }
    override func tableView(_ tableView: UITableView, cellForRowAt indexPath: IndexPath) -> UITableViewCell {
        let cell = UITableViewCell(style: .default, reuseIdentifier: nil)
        if indexPath.section == 0 {
            cell.selectionStyle = .none
            field.translatesAutoresizingMaskIntoConstraints = false; cell.contentView.addSubview(field)
            NSLayoutConstraint.activate([
                field.leadingAnchor.constraint(equalTo: cell.contentView.layoutMarginsGuide.leadingAnchor),
                field.trailingAnchor.constraint(equalTo: cell.contentView.layoutMarginsGuide.trailingAnchor),
                field.topAnchor.constraint(equalTo: cell.contentView.topAnchor, constant: 12),
                field.bottomAnchor.constraint(equalTo: cell.contentView.bottomAnchor, constant: -12)
            ])
        } else if indexPath.section == 1 {
            let size = sizes[indexPath.row]
            cell.textLabel?.text = "От \(size) мест"
            cell.accessoryType = count == size ? .checkmark : .none
            cell.tintColor = accent
        } else { cell.textLabel?.text = "Сбросить"; cell.textLabel?.textColor = accent }
        return cell
    }
    override func tableView(_ tableView: UITableView, didSelectRowAt indexPath: IndexPath) {
        if indexPath.section == 0 { field.becomeFirstResponder(); return }
        field.text = indexPath.section == 1 ? String(sizes[indexPath.row]) : ""
        field.resignFirstResponder(); changed()
    }
    @objc private func changed() {
        navigationItem.rightBarButtonItem?.isEnabled = count != nil
        tableView.reloadSections(IndexSet(integer: 1), with: .none)
    }
    @objc private func done() {
        guard let count, !finished else { return }; finished = true
        dismiss(animated: true) { self.apply(count) }
    }
}

private final class BookingServer: BookingSheet {
    private let field = UITextField()
    private let save: (String) -> String?
    private var error: String?
    init(value: String, save: @escaping (String) -> String?, close: @escaping () -> Void) {
        self.save = save; super.init(close: close)
        title = "Подключение"
        field.text = value
    }
    required init?(coder: NSCoder) { fatalError("init(coder:) has not been implemented") }
    override func viewDidLoad() {
        super.viewDidLoad()
        field.keyboardType = .URL; field.autocapitalizationType = .none; field.autocorrectionType = .no
        field.placeholder = "https://example.com"; field.accessibilityLabel = "Адрес сервера"
        field.font = .preferredFont(forTextStyle: .body); field.adjustsFontForContentSizeCategory = true
        navigationItem.rightBarButtonItem = UIBarButtonItem(title: "Сохранить", style: .done, target: self, action: #selector(done))
    }
    override func tableView(_ tableView: UITableView, numberOfRowsInSection section: Int) -> Int { 1 }
    override func tableView(_ tableView: UITableView, titleForFooterInSection section: Int) -> String? {
        error ?? "Адрес сервера бронирования."
    }
    override func tableView(_ tableView: UITableView, cellForRowAt indexPath: IndexPath) -> UITableViewCell {
        let cell = UITableViewCell(style: .default, reuseIdentifier: nil)
        field.translatesAutoresizingMaskIntoConstraints = false; cell.contentView.addSubview(field)
        NSLayoutConstraint.activate([
            field.leadingAnchor.constraint(equalTo: cell.contentView.layoutMarginsGuide.leadingAnchor),
            field.trailingAnchor.constraint(equalTo: cell.contentView.layoutMarginsGuide.trailingAnchor),
            field.topAnchor.constraint(equalTo: cell.contentView.topAnchor, constant: 12),
            field.bottomAnchor.constraint(equalTo: cell.contentView.bottomAnchor, constant: -12)
        ])
        return cell
    }
    @objc private func done() {
        error = save(field.text ?? "")
        if error == nil { finish() } else { tableView.reloadData(); field.becomeFirstResponder() }
    }
}

private final class BookingPhotos: UIPageViewController, UIPageViewControllerDataSource, UIPageViewControllerDelegate {
    private let urls: [String]
    private var index: Int
    private let close: () -> Void
    init(urls: [String], index: Int, close: @escaping () -> Void) {
        self.urls = urls; self.index = index; self.close = close
        super.init(transitionStyle: .scroll, navigationOrientation: .horizontal)
    }
    required init?(coder: NSCoder) { fatalError("init(coder:) has not been implemented") }
    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = .black
        dataSource = self; delegate = self
        navigationItem.rightBarButtonItem = UIBarButtonItem(title: "Закрыть", style: .done, target: self, action: #selector(done))
        setViewControllers([page(index)], direction: .forward, animated: false)
        updateTitle()
    }
    private func page(_ index: Int) -> BookingPhotoPage { BookingPhotoPage(url: urls[index], index: index) }
    private func updateTitle() { title = "\(index + 1) из \(urls.count)" }
    func pageViewController(_ pageViewController: UIPageViewController, viewControllerBefore viewController: UIViewController) -> UIViewController? {
        guard let page = viewController as? BookingPhotoPage, page.index > 0 else { return nil }
        return self.page(page.index - 1)
    }
    func pageViewController(_ pageViewController: UIPageViewController, viewControllerAfter viewController: UIViewController) -> UIViewController? {
        guard let page = viewController as? BookingPhotoPage, page.index + 1 < urls.count else { return nil }
        return self.page(page.index + 1)
    }
    func pageViewController(_ pageViewController: UIPageViewController, didFinishAnimating finished: Bool,
                            previousViewControllers: [UIViewController], transitionCompleted completed: Bool) {
        if completed, let page = viewControllers?.first as? BookingPhotoPage { index = page.index; updateTitle() }
    }
    func presentationCount(for pageViewController: UIPageViewController) -> Int { urls.count }
    func presentationIndex(for pageViewController: UIPageViewController) -> Int { index }
    @objc private func done() { dismiss(animated: true, completion: close) }
}

private final class BookingPhotoPage: UIViewController, UIScrollViewDelegate {
    let index: Int
    private let url: String
    private let scroll = UIScrollView()
    private let image = UIImageView()
    private let spinner = UIActivityIndicatorView(style: .large)
    private var task: URLSessionDataTask?
    init(url: String, index: Int) { self.url = url; self.index = index; super.init(nibName: nil, bundle: nil) }
    required init?(coder: NSCoder) { fatalError("init(coder:) has not been implemented") }
    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = .black
        scroll.delegate = self; scroll.minimumZoomScale = 1; scroll.maximumZoomScale = 4
        scroll.frame = view.bounds; scroll.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        view.addSubview(scroll)
        image.contentMode = .scaleAspectFit; image.accessibilityLabel = "Фотография аудитории"; image.isAccessibilityElement = true
        scroll.addSubview(image)
        spinner.color = .white; spinner.hidesWhenStopped = true
        spinner.translatesAutoresizingMaskIntoConstraints = false; view.addSubview(spinner)
        NSLayoutConstraint.activate([spinner.centerXAnchor.constraint(equalTo: view.centerXAnchor), spinner.centerYAnchor.constraint(equalTo: view.centerYAnchor)])
        loadPhoto()
    }
    override func viewDidLayoutSubviews() { super.viewDidLayoutSubviews(); if scroll.zoomScale == 1 { image.frame = scroll.bounds } }
    func viewForZooming(in scrollView: UIScrollView) -> UIView? { image }
    private func loadPhoto() {
        guard let url = URL(string: url) else { return }
        spinner.startAnimating()
        task = URLSession.shared.dataTask(with: url) { [weak self] data, response, error in
            let decoded = data.flatMap(UIImage.init(data:))
            DispatchQueue.main.async {
                guard let self else { return }; self.spinner.stopAnimating()
                if let decoded { self.image.image = decoded }
                else {
                    var config = UIButton.Configuration.plain()
                    config.title = "Повторить загрузку"; config.baseForegroundColor = .white
                    let retry = UIButton(configuration: config, primaryAction: UIAction { [weak self] action in
                        (action.sender as? UIView)?.removeFromSuperview(); self?.loadPhoto()
                    })
                    retry.translatesAutoresizingMaskIntoConstraints = false; self.view.addSubview(retry)
                    NSLayoutConstraint.activate([retry.centerXAnchor.constraint(equalTo: self.view.centerXAnchor), retry.centerYAnchor.constraint(equalTo: self.view.centerYAnchor)])
                }
            }
        }
        task?.resume()
    }
    deinit { task?.cancel() }
}


private final class BookingValueButton: UIButton {
    private let cell = UITableViewCell(style: .value1, reuseIdentifier: nil)
    init(title: String, click: @escaping () -> Void) {
        super.init(frame: .zero)
        cell.backgroundColor = .clear
        cell.isUserInteractionEnabled = false
        cell.accessoryType = .disclosureIndicator
        cell.textLabel?.font = .preferredFont(forTextStyle: .body)
        cell.detailTextLabel?.font = .preferredFont(forTextStyle: .body)
        cell.textLabel?.adjustsFontForContentSizeCategory = true
        cell.detailTextLabel?.adjustsFontForContentSizeCategory = true
        cell.detailTextLabel?.textColor = accent
        cell.textLabel?.numberOfLines = 0
        cell.detailTextLabel?.numberOfLines = 0
        cell.translatesAutoresizingMaskIntoConstraints = false; addSubview(cell)
        NSLayoutConstraint.activate([
            cell.leadingAnchor.constraint(equalTo: leadingAnchor), cell.trailingAnchor.constraint(equalTo: trailingAnchor),
            cell.topAnchor.constraint(equalTo: topAnchor), cell.bottomAnchor.constraint(equalTo: bottomAnchor)
        ])
        addAction(UIAction { _ in click() }, for: .touchUpInside)
        update(title: title)
    }
    required init?(coder: NSCoder) { fatalError("init(coder:) has not been implemented") }
    func update(title: String) {
        let parts = title.components(separatedBy: "\u{001f}")
        cell.textLabel?.text = parts.first
        cell.detailTextLabel?.text = parts.last
        accessibilityLabel = parts.joined(separator: ", ")
    }
    override var isHighlighted: Bool { didSet { cell.setHighlighted(isHighlighted, animated: true) } }
    override var isEnabled: Bool {
        didSet { cell.textLabel?.isEnabled = isEnabled; cell.detailTextLabel?.isEnabled = isEnabled }
    }
}
