@file:OptIn(ExperimentalComposeUiApi::class)

package `in`.procyk.savvry

import androidx.compose.runtime.*
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.window.ComposeViewport
import com.materialkolor.dynamicColorScheme
import com.materialkolor.ktx.toHex
import `in`.procyk.savvry.ui.SavvryAppTheme
import `in`.procyk.savvry.ui.Theme
import `in`.procyk.savvry.ui.toColors
import `in`.procyk.savvry.vm.PlatformContext
import kotlinx.browser.document
import kotlinx.browser.localStorage
import kotlinx.browser.window
import kotlinx.coroutines.await
import org.khronos.webgl.ArrayBuffer
import org.khronos.webgl.Int8Array
import org.w3c.dom.HTMLElement
import org.w3c.dom.HTMLHeadElement
import org.w3c.dom.HTMLMetaElement
import org.w3c.dom.asList
import org.w3c.fetch.Response
import kotlin.wasm.unsafe.UnsafeWasmMemoryApi
import kotlin.wasm.unsafe.withScopedMemoryAllocator


fun runSavvryWebApp() {
    val platformContext = PlatformContext()

    ComposeViewport(
        viewportContainerId = ComposeViewportId,
        configure = { isA11YEnabled = false }
    ) {
        val fontFamilyResolver = LocalFontFamilyResolver.current
        var fontsLoaded by remember { mutableStateOf(false) }

        when {
            fontsLoaded -> {
                SavvryAppTheme(platformContext) { context ->
                    val backgroundColor = SavvryAppTheme.colors.background
                    var storeLoaded by remember { mutableStateOf(false) }
                    var themeMode by remember { mutableStateOf(Theme.System) }
                    var seedColor by remember { mutableStateOf(Color(SavvryStore.Default.themeColor)) }

                    LaunchedEffect(context.store) {
                        context.store.updates.collect { snapshot ->
                            val effective = snapshot ?: SavvryStore.Default
                            themeMode = effective.darkMode
                            seedColor = Color(effective.themeColor)
                            storeLoaded = true
                        }
                    }

                    LaunchedEffect(storeLoaded, backgroundColor, themeMode, seedColor) {
                        if (!storeLoaded) return@LaunchedEffect
                        val root = document.documentElement as? HTMLElement ?: return@LaunchedEffect
                        val head = document.head ?: return@LaunchedEffect
                        val body = document.body ?: return@LaunchedEffect
                        val lightHex = dynamicColorScheme(seedColor = seedColor, isDark = false).toColors().background.toHex()
                        val darkHex = dynamicColorScheme(seedColor = seedColor, isDark = true).toColors().background.toHex()
                        val activeHex = backgroundColor.toHex()
                        syncBrowserTheme(
                            root = root,
                            head = head,
                            body = body,
                            activeHex = activeHex,
                            lightHex = lightHex,
                            darkHex = darkHex,
                            themeMode = themeMode,
                        )
                        document.getElementById(LoaderBoxId)?.remove()
                    }

                    SavvryAppInternal(
                        context = context,
                        initListId = when {
                            window.location.hash.isNotEmpty() -> window.location.hash.substring(1)
                            else -> null
                        }
                    )
                }
            }

            else -> {}
        }

        LaunchedEffect(Unit) {
            try {
                val notoColorEmojiBytes = loadRes(NotoColorEmoji)
                val fontFamily = FontFamily(listOf(Font("NotoColorEmoji", notoColorEmojiBytes)))
                fontFamilyResolver.preload(fontFamily)
            } catch (_: Throwable) {
            } finally {
                fontsLoaded = true
            }
        }
    }
}

private fun syncBrowserTheme(
    root: HTMLElement,
    head: HTMLHeadElement,
    body: HTMLElement,
    activeHex: String,
    lightHex: String,
    darkHex: String,
    themeMode: Theme,
) {
    root.style.setProperty("--background-color-light", lightHex)
    root.style.setProperty("--background-color-dark", darkHex)
    when (themeMode) {
        Theme.System -> {
            root.removeAttribute("data-theme")
            head.replaceThemeColor(
                defaultHex = activeHex,
                lightHex = lightHex,
                darkHex = darkHex,
            )
        }

        Theme.Light -> {
            root.setAttribute("data-theme", "light")
            head.replaceThemeColor(
                defaultHex = activeHex,
                lightHex = activeHex,
                darkHex = activeHex,
            )
        }

        Theme.Dark -> {
            root.setAttribute("data-theme", "dark")
            head.replaceThemeColor(
                defaultHex = activeHex,
                lightHex = activeHex,
                darkHex = activeHex,
            )
        }
    }
    runCatching {
        localStorage.setItem(ThemeModeStorageKey, themeMode.name.lowercase())
        localStorage.setItem(ThemeLightBgStorageKey, lightHex)
        localStorage.setItem(ThemeDarkBgStorageKey, darkHex)
    }
    refreshStatusStrip(body)
}

private fun HTMLHeadElement.replaceThemeColor(
    defaultHex: String,
    lightHex: String,
    darkHex: String,
) {
    children.asList()
        .filterIsInstance<HTMLMetaElement>()
        .filter { it.getAttribute("name") == "theme-color" }
        .forEach { it.remove() }

    fun addThemeColor(content: String, media: String? = null) {
        val node = document.createElement("meta").apply {
            setAttribute("name", "theme-color")
            setAttribute("content", content)
            if (media != null) setAttribute("media", media)
        }
        appendChild(node)
    }

    addThemeColor(defaultHex)
    addThemeColor(lightHex, "(prefers-color-scheme: light)")
    addThemeColor(darkHex, "(prefers-color-scheme: dark)")
}

private fun refreshStatusStrip(body: HTMLElement) {
    val replacement = (document.createElement("div") as HTMLElement).apply {
        id = StatusStripId
        setAttribute("aria-hidden", "true")
    }
    val current = document.getElementById(StatusStripId)
    val parent = current?.parentNode
    if (parent != null) {
        parent.replaceChild(replacement, current)
    } else {
        body.insertBefore(replacement, body.firstChild)
    }
}

private const val ComposeViewportId: String = "compose-viewport"
private const val StatusStripId: String = "status-strip"
private const val LoaderBoxId: String = "loader-box"
private const val ThemeModeStorageKey: String = "savvry.theme.mode"
private const val ThemeLightBgStorageKey: String = "savvry.theme.lightBg"
private const val ThemeDarkBgStorageKey: String = "savvry.theme.darkBg"
private const val NotoColorEmoji: String = "./NotoColorEmoji.ttf"

@OptIn(ExperimentalWasmJsInterop::class)
private suspend fun loadRes(url: String): ByteArray =
    window.fetch(url).await<Response>().arrayBuffer().await<ArrayBuffer>().toByteArray()


private fun ArrayBuffer.toByteArray(): ByteArray {
    val source = Int8Array(this, 0, byteLength)
    return jsInt8ArrayToKotlinByteArray(source)
}

@OptIn(ExperimentalWasmJsInterop::class)
@JsFun(
    """ (src, size, dstAddr) => {
        const mem8 = new Int8Array(wasmExports.memory.buffer, dstAddr, size);
        mem8.set(src);
    }
"""
)
private external fun jsExportInt8ArrayToWasm(src: Int8Array, size: Int, dstAddr: Int)

private fun jsInt8ArrayToKotlinByteArray(x: Int8Array): ByteArray {
    val size = x.length

    @OptIn(UnsafeWasmMemoryApi::class)
    return withScopedMemoryAllocator { allocator ->
        val memBuffer = allocator.allocate(size)
        val dstAddress = memBuffer.address.toInt()
        jsExportInt8ArrayToWasm(x, size, dstAddress)
        ByteArray(size) { i -> (memBuffer + i).loadByte() }
    }
}
