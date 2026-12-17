import BookingKit
import UIKit

final class NativeComponents: NSObject, IosNativeFactory {
    func profile(name: String, role: String, logout: @escaping () -> Void) -> UIViewController {
        BookingProfile(name: name, role: role, logout: logout)
    }
    func toggle(label: String, value: Bool, change: @escaping (KotlinBoolean) -> Void) -> UIView {
        BookingToggle(label: label, value: value) { change(KotlinBoolean(bool: $0)) }
    }
    func updateToggle(view: UIView, value: Bool, enabled: Bool) {
        (view as? BookingToggle)?.update(value: value, enabled: enabled)
    }
    func requestCard(value: String, click: @escaping () -> Void) -> UIView {
        BookingRequestCard(value: value, click: click)
    }
    func updateRequestCard(view: UIView, value: String, enabled: Bool) {
        (view as? BookingRequestCard)?.update(value: value, enabled: enabled)
    }
    func requestCardHeight(value: String, width: Double) -> Double {
        let card = BookingRequestCard(value: value, click: {})
        return ceil(card.systemLayoutSizeFitting(CGSize(width: width, height: 0),
            withHorizontalFittingPriority: .required, verticalFittingPriority: .fittingSizeLevel).height)
    }
    func requestDetails(value: String, action: @escaping (String) -> Void, close: @escaping () -> Void) -> UIViewController {
        present(BookingRequestDetails(value: value, action: action, close: close), height: 620)
    }
    func action(title: String, style: String, click: @escaping () -> Void) -> UIButton {
        if style == "row" { return BookingValueButton(title: title, click: click) }
        if style == "filter" || style == "activeFilter" {
            return BookingFilterButton(title: title, active: style == "activeFilter", click: click)
        }
        let primary = style == "primary" || style == "selectedDay"
        let tinted = style == "secondary"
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
        let button = UIButton(configuration: config, primaryAction: UIAction { _ in _ = click() })
        button.tintColor = style == "destructive" ? .systemRed : accent
        button.titleLabel?.numberOfLines = 0
        button.titleLabel?.adjustsFontForContentSizeCategory = true
        button.configuration?.titleAlignment = .center
        return button
    }

    func actionWidth(title: String, style: String) -> Double {
        if style == "row" || style == "filter" || style == "activeFilter" { return 0 }
        let button = action(title: title, style: style, click: {})
        return Double(ceil(button.sizeThatFits(CGSize(width: 10_000, height: 10_000)).width) + 2)
    }

    func updateAction(button: UIButton, title: String, enabled: Bool) {
        if let row = button as? BookingValueButton { row.update(title: title) }
        else if let filter = button as? BookingFilterButton { filter.update(title: title) }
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
    func photos(urls: [String], images: [String], index: Int32, close: @escaping () -> Void) -> UIViewController {
        let gallery = BookingPhotos(urls: urls, images: images, index: Int(index), close: { _ = close() })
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
    private let images: [String]
    private var index: Int
    private let close: () -> Void
    init(urls: [String], images: [String], index: Int, close: @escaping () -> Void) {
        self.urls = urls; self.images = images; self.index = index; self.close = close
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
    private func page(_ index: Int) -> BookingPhotoPage { BookingPhotoPage(url: urls[index], cached: images.indices.contains(index) ? images[index] : "", index: index) }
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
    private let cached: String
    private let scroll = UIScrollView()
    private let image = UIImageView()
    private let spinner = UIActivityIndicatorView(style: .large)
    private var task: URLSessionDataTask?
    init(url: String, cached: String, index: Int) { self.url = url; self.cached = cached; self.index = index; super.init(nibName: nil, bundle: nil) }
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
        if let data = Data(base64Encoded: cached), let ready = UIImage(data: data) { image.image = ready }
        else { loadPhoto() }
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


private final class BookingFilterChevron: UIView {
    private let stroke = CAShapeLayer()
    override init(frame: CGRect) {
        super.init(frame: frame)
        stroke.fillColor = UIColor.clear.cgColor
        stroke.lineWidth = 1.5; stroke.lineCap = .round; stroke.lineJoin = .round
        layer.addSublayer(stroke)
    }
    required init?(coder: NSCoder) { fatalError("init(coder:) has not been implemented") }
    override func layoutSubviews() {
        super.layoutSubviews()
        let path = UIBezierPath()
        path.move(to: CGPoint(x: 1, y: 2))
        path.addLine(to: CGPoint(x: bounds.midX, y: bounds.height - 3))
        path.addLine(to: CGPoint(x: bounds.width - 1, y: 2))
        stroke.frame = bounds; stroke.path = path.cgPath
        stroke.strokeColor = UIColor.label.resolvedColor(with: traitCollection).cgColor
    }
}

// A dedicated label keeps UIKit configuration updates from re-enabling title wrapping.
private final class BookingFilterButton: UIButton {
    private let active: Bool
    private let caption = UILabel()
    private let chevron = BookingFilterChevron()
    init(title: String, active: Bool, click: @escaping () -> Void) {
        self.active = active
        super.init(frame: .zero)
        backgroundColor = active ? accent.withAlphaComponent(0.12) : .clear
        layer.borderWidth = 1
        caption.textColor = .label
        caption.font = .systemFont(ofSize: 15)
        caption.numberOfLines = 1
        caption.lineBreakMode = .byClipping
        caption.adjustsFontSizeToFitWidth = true
        caption.minimumScaleFactor = 0.6
        caption.textAlignment = .center
        caption.isAccessibilityElement = false
        let stack = UIStackView(arrangedSubviews: [caption, chevron])
        stack.spacing = 5; stack.alignment = .center; stack.isUserInteractionEnabled = false
        stack.translatesAutoresizingMaskIntoConstraints = false; addSubview(stack)
        NSLayoutConstraint.activate([
            stack.leadingAnchor.constraint(equalTo: leadingAnchor, constant: 8),
            stack.trailingAnchor.constraint(equalTo: trailingAnchor, constant: -8),
            stack.centerYAnchor.constraint(equalTo: centerYAnchor),
            chevron.widthAnchor.constraint(equalToConstant: 12), chevron.heightAnchor.constraint(equalToConstant: 10)
        ])
        layer.borderColor = (active ? accent.withAlphaComponent(0.45) : UIColor.separator).cgColor
        addAction(UIAction { _ in click() }, for: .touchUpInside)
        update(title: title)
    }
    required init?(coder: NSCoder) { fatalError("init(coder:) has not been implemented") }
    override func layoutSubviews() {
        super.layoutSubviews()
        layer.cornerRadius = bounds.height / 2
        layer.borderColor = (active ? accent.withAlphaComponent(0.45) : UIColor.separator).resolvedColor(with: traitCollection).cgColor
    }
    override func traitCollectionDidChange(_ previousTraitCollection: UITraitCollection?) {
        super.traitCollectionDidChange(previousTraitCollection)
        setNeedsLayout()
    }
    func update(title: String) { caption.text = title; accessibilityLabel = title }
    override var isHighlighted: Bool { didSet { alpha = isHighlighted ? 0.6 : 1 } }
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

private final class BookingProfile: UITableViewController {
    private let name: String
    private let role: String
    private let logout: () -> Void
    init(name: String, role: String, logout: @escaping () -> Void) {
        self.name = name; self.role = role; self.logout = logout
        super.init(style: .insetGrouped)
    }
    required init?(coder: NSCoder) { fatalError("init(coder:) has not been implemented") }
    override func viewDidLoad() {
        super.viewDidLoad()
        tableView.backgroundColor = bookingBackground
        tableView.isScrollEnabled = false
    }
    override func numberOfSections(in tableView: UITableView) -> Int { 2 }
    override func tableView(_ tableView: UITableView, numberOfRowsInSection section: Int) -> Int { section == 0 ? 2 : 1 }
    override func tableView(_ tableView: UITableView, cellForRowAt path: IndexPath) -> UITableViewCell {
        let cell = UITableViewCell(style: .value1, reuseIdentifier: nil)
        if path.section == 0 {
            cell.textLabel?.text = path.row == 0 ? "Имя" : "Роль"
            cell.detailTextLabel?.text = path.row == 0 ? name : role
            cell.selectionStyle = .none
        } else {
            cell.textLabel?.text = "Выйти из аккаунта"
            cell.textLabel?.textColor = .systemRed
            cell.imageView?.image = UIImage(systemName: "rectangle.portrait.and.arrow.right")
            cell.imageView?.tintColor = .systemRed
        }
        cell.textLabel?.adjustsFontForContentSizeCategory = true
        cell.detailTextLabel?.adjustsFontForContentSizeCategory = true
        cell.textLabel?.numberOfLines = 0; cell.detailTextLabel?.numberOfLines = 0
        return cell
    }
    override func tableView(_ tableView: UITableView, didSelectRowAt path: IndexPath) {
        tableView.deselectRow(at: path, animated: true)
        if path.section == 1 { logout() }
    }
}

private final class BookingToggle: UIView {
    private let control = UISwitch()
    private let labelView = UILabel()
    private let surface = UIControl()
    init(label: String, value: Bool, change: @escaping (Bool) -> Void) {
        super.init(frame: .zero)
        backgroundColor = bookingBackground
        surface.layer.cornerRadius = 22
        surface.translatesAutoresizingMaskIntoConstraints = false; addSubview(surface)
        NSLayoutConstraint.activate([
            surface.leadingAnchor.constraint(equalTo: leadingAnchor), surface.trailingAnchor.constraint(equalTo: trailingAnchor),
            surface.topAnchor.constraint(equalTo: topAnchor), surface.bottomAnchor.constraint(equalTo: bottomAnchor)
        ])
        labelView.text = label; labelView.font = .systemFont(ofSize: 15, weight: .semibold)
        labelView.adjustsFontSizeToFitWidth = true; labelView.minimumScaleFactor = 0.65
        control.isOn = value; control.onTintColor = accent; control.accessibilityLabel = label
        control.transform = CGAffineTransform(scaleX: 0.65, y: 0.65)
        control.addAction(UIAction { [weak control] _ in if let control { change(control.isOn) } }, for: .valueChanged)
        surface.addAction(UIAction { [weak control] _ in
            guard let control else { return }; control.setOn(!control.isOn, animated: true); change(control.isOn)
        }, for: .touchUpInside)
        let switchBox = UIView()
        switchBox.addSubview(control); control.translatesAutoresizingMaskIntoConstraints = false
        NSLayoutConstraint.activate([
            switchBox.widthAnchor.constraint(equalToConstant: 34), switchBox.heightAnchor.constraint(equalToConstant: 24),
            control.centerXAnchor.constraint(equalTo: switchBox.centerXAnchor), control.centerYAnchor.constraint(equalTo: switchBox.centerYAnchor)
        ])
        let stack = UIStackView(arrangedSubviews: [labelView, switchBox])
        stack.spacing = 6; stack.alignment = .center
        labelView.setContentHuggingPriority(.required, for: .horizontal)
        stack.translatesAutoresizingMaskIntoConstraints = false; surface.addSubview(stack)
        NSLayoutConstraint.activate([
            stack.leadingAnchor.constraint(equalTo: surface.leadingAnchor, constant: 10),
            stack.trailingAnchor.constraint(lessThanOrEqualTo: surface.trailingAnchor, constant: -10),
            stack.topAnchor.constraint(equalTo: surface.topAnchor), stack.bottomAnchor.constraint(equalTo: surface.bottomAnchor)
        ])
        update(value: value, enabled: true)
    }
    required init?(coder: NSCoder) { fatalError("init(coder:) has not been implemented") }
    func update(value: Bool, enabled: Bool) {
        control.setOn(value, animated: false); control.isEnabled = enabled; surface.isEnabled = enabled
        labelView.isEnabled = enabled
        labelView.textColor = value ? accent : .label
        surface.backgroundColor = value ? accent.withAlphaComponent(0.16) : .secondarySystemGroupedBackground
    }
}

private struct NativeRequest: Decodable {
    let id: Int64
    let title: String
    let room: String
    let start: String
    let end: String
    let status: String
    let statusLabel: String
    let reason: String?
    let canCancel: Bool
    let canApprove: Bool
    static func decode(_ value: String) -> NativeRequest? { try? JSONDecoder().decode(Self.self, from: Data(value.utf8)) }
    var color: UIColor { status == "APPROVED" ? .systemGreen : status == "CANCELLED" ? .systemRed : .systemOrange }
    var icon: String { status == "APPROVED" ? "checkmark.circle.fill" : status == "CANCELLED" ? "xmark.circle.fill" : "clock.fill" }
}

private final class BookingRequestCard: UIView {
    private let button = UIButton()
    private let stack = UIStackView()
    private var value = ""
    init(value: String, click: @escaping () -> Void) {
        super.init(frame: .zero)
        backgroundColor = bookingBackground
        button.layer.cornerRadius = 18
        button.addAction(UIAction { _ in click() }, for: .touchUpInside)
        button.translatesAutoresizingMaskIntoConstraints = false; addSubview(button)
        stack.axis = .vertical; stack.spacing = 8; stack.isUserInteractionEnabled = false
        stack.translatesAutoresizingMaskIntoConstraints = false; button.addSubview(stack)
        NSLayoutConstraint.activate([
            button.leadingAnchor.constraint(equalTo: leadingAnchor), button.trailingAnchor.constraint(equalTo: trailingAnchor),
            button.topAnchor.constraint(equalTo: topAnchor), button.bottomAnchor.constraint(equalTo: bottomAnchor),
            stack.leadingAnchor.constraint(equalTo: button.leadingAnchor, constant: 18),
            stack.trailingAnchor.constraint(equalTo: button.trailingAnchor, constant: -18),
            stack.topAnchor.constraint(equalTo: button.topAnchor, constant: 16),
            stack.bottomAnchor.constraint(equalTo: button.bottomAnchor, constant: -16)
        ])
        update(value: value, enabled: true)
    }
    required init?(coder: NSCoder) { fatalError("init(coder:) has not been implemented") }
    func update(value: String, enabled: Bool) {
        button.isEnabled = enabled
        guard value != self.value, let request = NativeRequest.decode(value) else { return }
        self.value = value
        stack.arrangedSubviews.forEach { $0.removeFromSuperview() }
        button.backgroundColor = request.color.withAlphaComponent(0.10)
        func label(_ text: String, _ style: UIFont.TextStyle, _ color: UIColor = .label) -> UILabel {
            let label = UILabel(); label.text = text; label.font = .preferredFont(forTextStyle: style)
            label.adjustsFontForContentSizeCategory = true; label.numberOfLines = 0; label.textColor = color
            stack.addArrangedSubview(label); return label
        }
        _ = label(request.title, .headline)
        let status = UIStackView(); status.spacing = 6; status.alignment = .center
        let image = UIImageView(image: UIImage(systemName: request.icon)); image.tintColor = request.color
        image.setContentHuggingPriority(.required, for: .horizontal)
        let state = UILabel(); state.text = request.statusLabel; state.font = .preferredFont(forTextStyle: .subheadline)
        state.textColor = request.color; state.adjustsFontForContentSizeCategory = true; state.numberOfLines = 0
        status.addArrangedSubview(image); status.addArrangedSubview(state); stack.addArrangedSubview(status)
        _ = label(request.room, .body)
        _ = label("Начало: " + request.start + "\nКонец: " + request.end, .subheadline, .secondaryLabel)
        if let reason = request.reason, !reason.isEmpty { _ = label(reason, .subheadline, .secondaryLabel) }
        button.accessibilityLabel = [request.title, request.statusLabel, request.room, request.start, request.end].joined(separator: ", ")
        button.accessibilityHint = "Открыть информацию о заявке"
    }
}

private final class BookingRequestDetails: BookingSheet {
    private let request: NativeRequest?
    private let action: (String) -> Void
    private var rows: [(String, String)] {
        guard let request else { return [] }
        var rows = [("Название", request.title), ("Аудитория", request.room), ("Начало", request.start),
                    ("Конец", request.end), ("Статус", request.statusLabel)]
        if let reason = request.reason, !reason.isEmpty { rows.append(("Причина отмены", reason)) }
        return rows
    }
    private var actions: [(String, String)] {
        guard let request else { return [] }
        var result: [(String, String)] = []
        if request.canApprove { result.append(("approve", "Одобрить заявку")) }
        if request.canCancel { result.append(("cancel", "Отменить заявку")) }
        return result
    }
    init(value: String, action: @escaping (String) -> Void, close: @escaping () -> Void) {
        request = NativeRequest.decode(value); self.action = action
        super.init(close: close); title = "Заявка"
    }
    required init?(coder: NSCoder) { fatalError("init(coder:) has not been implemented") }
    override func viewDidLoad() {
        super.viewDidLoad()
        navigationItem.leftBarButtonItem?.title = "Закрыть"
    }
    override func numberOfSections(in tableView: UITableView) -> Int { actions.isEmpty ? 1 : 2 }
    override func tableView(_ tableView: UITableView, numberOfRowsInSection section: Int) -> Int { section == 0 ? rows.count : actions.count }
    override func tableView(_ tableView: UITableView, cellForRowAt path: IndexPath) -> UITableViewCell {
        let cell = UITableViewCell(style: .subtitle, reuseIdentifier: nil)
        if path.section == 0 {
            cell.textLabel?.text = rows[path.row].0
            cell.detailTextLabel?.text = rows[path.row].1
            cell.detailTextLabel?.font = .preferredFont(forTextStyle: .body)
            cell.detailTextLabel?.numberOfLines = 0
            cell.selectionStyle = .none
            if path.row == 4 { cell.detailTextLabel?.textColor = request?.color; cell.imageView?.image = UIImage(systemName: request?.icon ?? "clock"); cell.imageView?.tintColor = request?.color }
        } else {
            cell.textLabel?.text = actions[path.row].1
            cell.textLabel?.textColor = actions[path.row].0 == "cancel" ? .systemRed : accent
        }
        cell.textLabel?.adjustsFontForContentSizeCategory = true
        cell.detailTextLabel?.adjustsFontForContentSizeCategory = true
        return cell
    }
    override func tableView(_ tableView: UITableView, didSelectRowAt path: IndexPath) {
        guard path.section == 1, !finished else { return }
        finished = true
        let selected = actions[path.row].0
        dismiss(animated: true) { self.action(selected) }
    }
}
