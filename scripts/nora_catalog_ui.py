"""Offline catalog checks shared by the disposable emulator tests."""


def import_button(tree, package):
    """Compose can expose the text under a separate, disabled button node."""
    def visit(node, button=None):
        if node.get("enabled") == "false" or node.get("class") == "android.widget.EditText":
            return None
        if node.get("package") == package:
            if node.get("clickable") == "true":
                button = node.get("bounds")
            if button and "وارد کردن" in (node.get("text"), node.get("content-desc")):
                return button
        for child in node:
            bounds = visit(child, button)
            if bounds:
                return bounds
        return None
    return visit(tree)


def location_controls(find):
    """Changing sort or source is local and reset must collapse the filter panel."""
    find("فیلتر پینگ و مرتب‌سازی", tap=True)
    find("موقعیت ورودی")
    find("کمترین پینگ", tap=True)
    find("نامشخص", tap=True)
    find("حذف فیلترها", tap=True)
    nodes = find("فیلتر پینگ و مرتب‌سازی")
    assert not any(label in ("حذف فیلترها", "موقعیت ورودی") for label, _ in nodes)


def subscription_controls(find):
    """Order and group filter can be combined, and one action resets both."""
    find("ترتیب  انتخاب‌شده در ابتدا", tap=True)
    find("بیشترین کانفیگ", tap=True)
    find("ترتیب  بیشترین کانفیگ")
    find("اشتراک آنلاین", tap=True)
    find("گروهی با این شرایط پیدا نشد")
    find("نمایش همهٔ گروه‌ها", tap=True)
    nodes = find("ترتیب  انتخاب‌شده در ابتدا")
    assert not any("گروهی با این شرایط" in label for label, _ in nodes)
