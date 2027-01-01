"""Real Chrome checks for the read-only, simulated Nora theme studio."""
from pathlib import Path
import shutil
from playwright.sync_api import sync_playwright

OUT = Path('theme-studio-previews')
OUT.mkdir(exist_ok=True)
BASE = 'http://127.0.0.1:8217'
chrome = shutil.which('google-chrome')
assert chrome, 'GitHub runner Chrome required'
with sync_playwright() as pw:
    browser = pw.chromium.launch(executable_path=chrome)
    for width, height in ((1440, 900), (390, 844), (320, 725)):
        page = browser.new_page(viewport={'width': width, 'height': height}, reduced_motion='reduce')
        errors, writes = [], []
        page.on('pageerror', lambda error: errors.append(str(error)))
        page.on('request', lambda request: writes.append(request.url) if request.method != 'GET' else None)
        page.goto(BASE + '/admin', wait_until='networkidle')
        assert page.locator('html').get_attribute('dir') == 'rtl'
        page.locator('#scene-gallery .scene-card').nth(16).wait_for()
        assert page.locator('#scene-gallery .scene-card').count() == 17
        page.evaluate("document.querySelectorAll('img').forEach(img=>img.loading='eager')")
        # Do not relax the production CSP: Playwright wait_for_function uses eval
        # internally on some Chrome paths. Poll decoded image state directly instead.
        for attempt in range(60):
            images_ready = page.evaluate("() => Array.from(document.querySelectorAll('img')).every(img=>img.complete && img.naturalWidth>0)")
            if images_ready:
                break
            page.wait_for_timeout(100)
        assert images_ready, page.evaluate("() => Array.from(document.querySelectorAll('img')).filter(img=>!img.complete || !img.naturalWidth).map(img=>img.getAttribute('src'))")
        assert page.evaluate('document.documentElement.scrollWidth <= window.innerWidth')
        page.locator('#sim-clock').fill('2027-01-01T12:00')
        assert page.locator('#preview-image').get_attribute('src') == '/admin/scene-preview/winter'
        card = page.locator('[data-scene=nowruz]')
        card.focus()
        page.keyboard.press('Enter')
        assert card.get_attribute('aria-pressed') == 'true'
        assert page.locator('select[name=sceneId]').input_value() == 'nowruz'
        assert page.locator('#scene-gallery [aria-pressed=true]').count() == 1
        page.evaluate('window.scrollTo(0,0)')
        if width != 320:
            page.screenshot(path=str(OUT / f'theme-studio-{width}.png'), full_page=True)
        page.goto(BASE + '/admin/assets', wait_until='networkidle')
        assert page.locator('#list').get_by_text('هنوز تصویری بارگذاری نشده است.').is_visible()
        assert page.evaluate('document.documentElement.scrollWidth <= window.innerWidth')
        if width != 320:
            page.screenshot(path=str(OUT / f'asset-studio-{width}.png'), full_page=True)
        assert not errors, errors
        assert not writes, writes
        print(width, 'RTL, all 17 decoded images, keyboard selection, simulator and asset empty state verified')
        page.close()
    browser.close()
