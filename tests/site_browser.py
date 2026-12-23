"""Browser regression checks against deterministic release fixtures, with no live downloads."""
from playwright.sync_api import sync_playwright
import shutil
base = 'http://127.0.0.1:8216/noraproxy/'

def release():
    data = {'tag_name': 'v0.3.9', 'draft': False, 'prerelease': False, 'body': '• گزارش جدید\n• تغییرات جدید \n<script>xss()</script>', 'published_at': '2026-12-16T08:30:00Z', 'assets': []}
    for abi in ('', 'arm64-v8a', 'armeabi-v7a', 'x86_64', 'x86'):
        name = ('NoraLite-0.3.9-' + abi if abi else 'NoraProxy-0.3.9') + '.apk'
        for suffix in ('', '.sha256'):
            data['assets'].append(dict(name=name + suffix, size=84 if suffix else 50200474 if abi else 95161134, state='uploaded', browser_download_url='https://github.com/hazhanhasani/noraproxy/releases/download/v0.3.9/' + name + suffix))
    return data
with sync_playwright() as pw:
    browser = pw.chromium.launch(executable_path=shutil.which('google-chrome'))
    for w, h in ((1440, 940), (390, 844), (320, 725), (768, 1024), (945, 820), (1280, 790)):
        page = browser.new_page(viewport={'width': w, 'height': h}, reduced_motion='reduce')
        errors = []
        page.on('pageerror', lambda e: errors.append(str(e)))
        page.route('https://api.github.com/**', lambda r: r.fulfill(json=[release()]))
        page.goto(base, wait_until='networkidle')
        page.evaluate('document.fonts.ready')
        assert page.evaluate('document.documentElement.scrollWidth <= window.innerWidth')
        assert not page.locator('#preview-home').get_by_text('کیفیت مسیر فعال').count()
        assert page.locator('.preview-banner').is_visible() and page.locator('.preview-usage').is_visible()
        assert page.evaluate('document.fonts.check("700 24px Vazir")')
        if w in (1440, 390, 320):
            page.screenshot(path=f'previews/site{w}.png')
        if w in (390, 1440):
            page.screenshot(path=f'previews/site-full{w}.png', full_page=True)
        for tab in ['locations', 'groups', 'settings', 'home']:
            page.locator('[aria-controls=preview-' + tab + ']').click()
            assert page.locator('#preview-' + tab).is_visible()
            assert page.locator('.tabs button[aria-pressed=true]').count() == 1
            over = page.locator('.glass').evaluate('(e)=>e.scrollHeight-e.clientHeight')
            assert over <= 1, (w, tab, over)
        if w <= 900:
            page.locator('.menu-toggle').click()
            assert page.locator('#mobile-menu').is_visible()
            page.keyboard.press('Escape')
            assert not page.locator('#mobile-menu').is_visible()
        windows = page.locator('#windows-installer')
        assert windows.is_visible()
        assert windows.get_attribute('href').endswith('/NoraProxy-Xray-Setup-0.2.6-win-x64.exe')
        assert page.locator('#windows-checksum').get_attribute('href') == windows.get_attribute('href') + '.sha256'
        detail = page.locator('#windows-release-detail').inner_text()
        assert 'امضای ناشر ندارد' in page.locator('#windows-warning').inner_text()
        assert 'بدون حذف نسخهٔ قبلی' in detail
        assert 'اگر ۰٫۲٫۵ دارید' in detail
        assert page.locator('#windows-release-notes').get_attribute('href').endswith('/windows-preview-v0.2.6')
        assert '۰٫۲٫۶' in page.locator('#windows-version').inner_text()
        upgrade = page.locator('#windows-upgrade')
        assert upgrade.is_visible()
        assert upgrade.get_attribute('href').endswith('/NoraProxy-Setup-0.2.6-win-x64.exe')
        assert page.locator('#windows-upgrade-checksum').get_attribute('href') == upgrade.get_attribute('href') + '.sha256'
        page.locator('.hero-actions a[href="#windows-download"]').click()
        assert page.url.endswith('#windows-download')
        page.locator('#hero-download').click()
        assert page.url.endswith('#download')
        assert page.locator('#package option').count() == 5
        page.locator('#package').select_option('1')
        assert page.locator('#release-download').get_attribute('href').endswith('arm64-v8a.apk')
        assert page.locator('#release-note a').get_attribute('href').endswith('arm64-v8a.apk.sha256')
        assert not page.locator('#release-changes script').count()
        page.locator('#release-changes summary').click()
        page.locator('#faq details').first.locator('summary').click()
        assert not errors, errors
        print(w, 'ok')
        page.close()
    page = browser.new_page(viewport={'width': 1366, 'height': 800})
    for mode in ('offline', 'invalid', 'current', 'bad_hash', 'draft'):
        data = release()
        if mode == 'invalid':
            data['assets'][0]['browser_download_url'] = 'https://example.org/fake.apk'
        if mode == 'current':
            data['assets'] = data['assets'][:2]
            data['body'] = 'English body'
        if mode == 'bad_hash':
            data['assets'][3]['browser_download_url'] = 'https://example.org/fake.apk.sha256'
        if mode == 'draft':
            data['draft'] = True
        page.route('https://api.github.com/**', lambda r: r.fulfill(json=[data]) if mode != 'offline' else r.abort())
        page.goto(base, wait_until='networkidle')
        assert not page.locator('[href^="https://example.org"]').count()
        assert page.locator('#windows-installer').get_attribute('href').endswith('/NoraProxy-Xray-Setup-0.2.6-win-x64.exe')
        assert page.locator('#windows-checksum').get_attribute('href') == page.locator('#windows-installer').get_attribute('href') + '.sha256'
        assert 'پیش‌نمایش ۰٫۲٫۶' in page.locator('#windows-version').inner_text()
        if mode == 'bad_hash':
            assert page.locator('#package option').count() == 4
        elif mode == 'current':
            assert not page.locator('#package-field').is_visible()
            assert not page.locator('#release-changes').is_visible()
            assert page.locator('#release-download').get_attribute('href').endswith('NoraProxy-0.3.9.apk')
        else:
            assert page.locator('#release-download').get_attribute('href').endswith('/NoraProxy-0.3.8.apk')
        page.unroute('https://api.github.com/**')
    print('fallback suite ok')

    def windows_release(tag, prerelease=False, draft=False, missing_checksum=False, untrusted=False):
        version = tag.removeprefix('windows-v')
        name = f'NoraProxy-Setup-{version}-win-x64.msi'
        assets = []
        for suffix in ('', '.sha256'):
            if suffix and missing_checksum:
                continue
            url = f'https://github.com/hazhanhasani/noraproxy/releases/download/{tag}/{name}{suffix}'
            assets.append(dict(name=name + suffix, size=94 if suffix else 50200474, state='uploaded',
                               browser_download_url='https://example.org/fake.msi' if untrusted else url))
        return dict(tag_name=tag, prerelease=prerelease, draft=draft, assets=assets)

    feed = [
        windows_release('windows-v8.0.0', missing_checksum=True),
        windows_release('windows-v7.0.0', untrusted=True),
        windows_release('windows-v6.0.0', draft=True),
        windows_release('windows-v5.0.0-beta.1', prerelease=True),
        windows_release('windows-v2.10.0'),
        windows_release('windows-v2.9.9'),
        release(),
    ]
    page.route('https://api.github.com/**', lambda r: r.fulfill(json=feed))
    page.goto(base, wait_until='networkidle')
    assert page.locator('#windows-installer').get_attribute('href').endswith('/NoraProxy-Setup-2.10.0-win-x64.msi')
    assert page.locator('#windows-checksum').get_attribute('href').endswith('/NoraProxy-Setup-2.10.0-win-x64.msi.sha256')
    assert page.locator('#windows-release-notes').get_attribute('href').endswith('/windows-v2.10.0')
    assert 'پایدار' in page.locator('#windows-kicker').inner_text()
    assert page.locator('#windows-desktop-upgrade').is_hidden()
    assert 'یکپارچه' not in page.locator('#windows-checksum').inner_text()
    assert page.locator('#release-download').get_attribute('href').endswith('NoraProxy-0.3.9.apk')
    page.unroute('https://api.github.com/**')
    print('separate stable channels and Windows download verification passed')

    # A newer preview is used only when both installer/checksum pairs are present.
    def preview_release(version):
        tag = 'windows-preview-v' + version
        names = [f'NoraProxy-Xray-Setup-{version}-win-x64.exe',f'NoraProxy-Setup-{version}-win-x64.exe']
        return dict(tag_name=tag, prerelease=True, draft=False, assets=[
            dict(name=n+s, size=94 if s else 50200474, state='uploaded',
                 browser_download_url=f'https://github.com/hazhanhasani/noraproxy/releases/download/{tag}/{n}{s}')
            for n in names for s in ('','.sha256')])
    preview = preview_release('0.2.7')
    broken = preview_release('0.2.8')
    broken['assets'].pop()
    page.route('https://api.github.com/**', lambda r: r.fulfill(json=[broken, preview, release()]))
    page.goto(base, wait_until='networkidle')
    assert page.locator('#windows-installer').get_attribute('href').endswith('NoraProxy-Xray-Setup-0.2.7-win-x64.exe')
    assert page.locator('#windows-upgrade').get_attribute('href').endswith('NoraProxy-Setup-0.2.7-win-x64.exe')
    assert 'پیش‌نمایش' in page.locator('#hero-windows').inner_text()
    assert page.locator('#windows-warning').is_visible()
    assert page.locator('#android-release-notes').get_attribute('href').endswith('/v0.3.9')
    assert 'بررسی شدند' in page.locator('#release-catalog-status').inner_text()
    page.unroute('https://api.github.com/**')
    print('dynamic preview and platform-specific release notes passed')
    offline = browser.new_page(viewport={'width':320,'height':725}, java_script_enabled=False)
    offline.goto(base)
    assert offline.locator('#release-download').get_attribute('href').endswith('NoraProxy-0.3.8.apk')
    assert offline.locator('#android-release-notes').get_attribute('href').endswith('/v0.3.8')
    assert offline.locator('#release-note a').get_attribute('href').endswith('NoraProxy-0.3.8.apk.sha256')
    assert offline.locator('#windows-installer').get_attribute('href').endswith('NoraProxy-Xray-Setup-0.2.6-win-x64.exe')
    offline.close()
    print('no-JavaScript platform fallbacks passed')


    # Panel fixtures are generated from a disposable SQLite database outside the Pages tree.
    for w in (1366, 390, 320):
        panel = browser.new_page(viewport={'width': w, 'height': 850})
        panel.goto('http://127.0.0.1:8216/panel.html')
        names = panel.locator("form select").evaluate_all("items => items.map(item => item.name)")
        assert sorted(names) == ["api", "code", "days", "platform", "version"], names
        assert panel.locator("select[name=platform]").input_value() == "android"
        assert panel.locator('.bin').count() == 7
        assert panel.evaluate('document.documentElement.scrollWidth <= window.innerWidth')
        # Measure the rendered bars once the initial scale animation has settled.
        panel.evaluate('Promise.all(document.getAnimations().map(a => a.finished))')
        heights = panel.locator('.bin i').evaluate_all('bars=>bars.map(b=>b.getBoundingClientRect().height)')
        assert heights[0] > 2 and heights[2] <= 2 and heights[1] > heights[0], heights
        panel.locator('details summary').click()
        assert panel.locator('tbody tr').count() == 7
        panel.screenshot(path=f'previews/panel{w}.png', full_page=True)
        panel.close()
    print('panel layout ok')
