package cn.heyread.app.navigation

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.Toast

private fun Context.tryOpen(intent: Intent): Boolean =
  try {
    startActivity(intent)
    true
  } catch (_: ActivityNotFoundException) {
    false
  } catch (_: SecurityException) {
    false
  }

// Resolve generic web handlers first so verified links and user defaults cannot reopen HeyRead.
@Suppress("DEPRECATION")
private fun Context.openBrowser(uri: Uri): Boolean {
  val probe = Intent(Intent.ACTION_VIEW, Uri.parse("https://example.invalid/"))
    .addCategory(Intent.CATEGORY_BROWSABLE)
  val packages = packageManager.queryIntentActivities(probe, PackageManager.MATCH_DEFAULT_ONLY)
    .asSequence()
    .filter { it.activityInfo.exported && it.activityInfo.packageName != packageName }
    .map { it.activityInfo.packageName }
    .distinct()
    .toList()
  if (packages.isEmpty()) return false
  val defaultPackage = packageManager.resolveActivity(probe, PackageManager.MATCH_DEFAULT_ONLY)
    ?.activityInfo
    ?.takeIf { it.exported }
    ?.packageName
    ?.takeIf { it in packages }
  if (defaultPackage != null && tryOpen(Intent(probe).setData(uri).setPackage(defaultPackage))) {
    return true
  }
  val browsers = packages.map { Intent(probe).setData(uri).setPackage(it) }
  if (browsers.size == 1) return tryOpen(browsers.first())
  return tryOpen(
    Intent.createChooser(browsers.first(), "选择浏览器")
      .putExtra(Intent.EXTRA_INITIAL_INTENTS, browsers.drop(1).toTypedArray())
  )
}

internal fun Context.openExternalLink(raw: String, preferOfficial: Boolean = false) {
  val uri = Uri.parse(raw).normalizeScheme()
  val web = uri.scheme == "https" || uri.scheme == "http"
  val view = Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE)
  if (preferOfficial && (web || uri.scheme == "heybox") &&
      tryOpen(Intent(view).setPackage("com.max.xiaoheihe"))) return
  if (web && openBrowser(uri)) return
  if (!web && uri.scheme in setOf("mailto", "tel", "geo") && tryOpen(view)) return
  Toast.makeText(this, "未找到能打开此链接的应用", Toast.LENGTH_SHORT).show()
}
