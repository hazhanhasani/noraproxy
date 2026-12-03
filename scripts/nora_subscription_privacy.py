"""Keep Nora's pinned upstream subscription refresh logs free of credentials."""
from pathlib import Path


def redact_subscription_refresh_logs(source: str) -> str:
    """Replace only the audited method's pinned log anchors; fail closed on drift."""
    start = "    fun updateConfigViaSub(it: SubscriptionCache): SubscriptionUpdateResult {\n"
    end = "\n    /**\n     * Removes invalid server configurations"
    untrusted_first = '            LogUtil.i(AppConfig.TAG, url)\n'
    edits = (
        (untrusted_first, ""),
        (
            '            } catch (e: Exception) {\n'
            '                LogUtil.e(AppConfig.ANG_PACKAGE, "Update subscription: proxy not ready or other error", e)\n',
            '            } catch (_: Exception) {\n'
            '                LogUtil.e(AppConfig.ANG_PACKAGE, "Subscription refresh via proxy failed")\n',
        ),
        (
            '                } catch (e: Exception) {\n'
            '                    LogUtil.e(AppConfig.TAG, "Update subscription: Failed to get URL content with user agent", e)\n',
            '                } catch (_: Exception) {\n'
            '                    LogUtil.e(AppConfig.TAG, "Direct subscription refresh failed")\n',
        ),
        (
            '                LogUtil.i(AppConfig.TAG, "Subscription updated: ${it.subscription.remarks}, $count configs")\n',
            '                LogUtil.i(AppConfig.TAG, "Subscription updated: $count configs")\n',
        ),
        (
            '        } catch (e: Exception) {\n'
            '            LogUtil.e(AppConfig.TAG, "Failed to update config via subscription", e)\n',
            '        } catch (_: Exception) {\n'
            '            LogUtil.e(AppConfig.TAG, "Subscription refresh failed")\n',
        ),
    )
    if source.count(start) != 1:
        raise ValueError("Pinned subscription refresh method missing or duplicated")
    lo = source.index(start)
    hi = source.index(end, lo + len(start))
    method = source[lo:hi]
    for old, new in edits:
        if method.count(old) != 1:
            raise ValueError("Pinned subscription refresh logging anchor missing or duplicated")
        method = method.replace(old, new, 1)
    return source[:lo] + method + source[hi:]


def protect_subscription_refresh_logs(path: Path) -> None:
    original = path.read_text(encoding="utf-8")
    path.write_text(redact_subscription_refresh_logs(original), encoding="utf-8")
