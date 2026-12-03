"""Test release overlay scope and refusal when pinned source drifts."""
import unittest

from scripts.nora_subscription_privacy import redact_subscription_refresh_logs


PINNED_SHAPE = """    fun anotherMethod() {
        LogUtil.i(AppConfig.TAG, url)
    }

    fun updateConfigViaSub(it: SubscriptionCache): SubscriptionUpdateResult {
        try {
            LogUtil.i(AppConfig.TAG, url)
            val config = try {
                fetchThroughProxy(url, requestHeaders)
            } catch (e: Exception) {
                LogUtil.e(AppConfig.ANG_PACKAGE, "Update subscription: proxy not ready or other error", e)
                ""
            }
            if (config.isEmpty()) {
                try {
                    fetchDirectly(url, requestHeaders)
                } catch (e: Exception) {
                    LogUtil.e(AppConfig.TAG, "Update subscription: Failed to get URL content with user agent", e)
                    ""
                }
            }
            if (count > 0) {
                LogUtil.i(AppConfig.TAG, "Subscription updated: ${it.subscription.remarks}, $count configs")
                return SubscriptionUpdateResult(successCount = 1)
            }
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "Failed to update config via subscription", e)
            return SubscriptionUpdateResult(failureCount = 1)
        }
    }

    /**
     * Removes invalid server configurations.
     */
"""


class NoraSubscriptionPrivacyTest(unittest.TestCase):
    def test_only_subscription_refresh_logs_are_sanitized(self):
        result = redact_subscription_refresh_logs(PINNED_SHAPE)
        self.assertEqual(result.count("LogUtil.i(AppConfig.TAG, url)"), 1)
        self.assertNotIn("it.subscription.remarks", result)
        self.assertNotIn("catch (e:", result)
        self.assertNotIn(", e)", result)
        self.assertIn('Subscription updated: $count configs', result)
        self.assertIn("fetchThroughProxy(url, requestHeaders)", result)
        self.assertIn("fetchDirectly(url, requestHeaders)", result)
        self.assertIn("SubscriptionUpdateResult(successCount = 1)", result)

    def test_overlay_fails_closed_if_audited_call_changes(self):
        with self.assertRaisesRegex(ValueError, "logging anchor"):
            redact_subscription_refresh_logs(PINNED_SHAPE.replace("Failed to update config via subscription", "changed next version"))
