"""Keep pinned Geo asset tests hermetic without replacing production MMKV or HTTP."""
from pathlib import Path


def _replace(path: Path, old: str, new: str) -> None:
    text = path.read_text(encoding="utf-8")
    if text.count(old) != 1:
        raise SystemExit(f"Unexpected Geo asset testability anchor: {path}: {old[:90]}")
    path.write_text(text.replace(old, new, 1), encoding="utf-8")


def prepare_geo_asset_tests(app: Path) -> None:
    view_model = app / "src/main/java/com/v2ray/ang/vm/UserAssetViewModel.kt"
    test = app / "src/test/java/com/v2ray/ang/ui/userasset/UserAssetViewModelTest.kt"
    _replace(view_model,
             "class UserAssetViewModel(application: Application) : BaseViewModel(application) {",
             """class UserAssetViewModel internal constructor(
    application: Application,
    initialGeoFilesSource: String,
    private val savedAssets: () -> List<AssetUrlCache>? = { MmkvManager.decodeAssetUrls() },
    private val downloadAsset: (UrlContentRequest, File) -> DownloadResult = { request, file ->
        HttpUtil.downloadToFile(request, file)
    }
) : BaseViewModel(application) {
    // AndroidViewModelFactory continues using this exact public constructor.
    constructor(application: Application) : this(
        application,
        MmkvManager.decodeSettingsString(AppConfig.PREF_GEO_FILES_SOURCES)
            ?: AppConfig.GEO_FILES_SOURCES.first()
    )""")
    _replace(view_model, "MutableStateFlow(loadGeoFilesSource())", "MutableStateFlow(initialGeoFilesSource)")
    _replace(view_model, """    private fun loadGeoFilesSource(): String {
        return MmkvManager.decodeSettingsString(AppConfig.PREF_GEO_FILES_SOURCES) ?: AppConfig.GEO_FILES_SOURCES.first()
    }

""", "")
    _replace(view_model, "buildAssetList(MmkvManager.decodeAssetUrls(), geoFilesSource)",
             "buildAssetList(savedAssets(), geoFilesSource)")
    _replace(view_model, "when (HttpUtil.downloadToFile(request, temp))", "when (downloadAsset(request, temp))")
    _replace(test, "    private val viewModel = UserAssetViewModel(mock(Application::class.java))",
             """    private val viewModel = UserAssetViewModel(
        application = mock(Application::class.java),
        initialGeoFilesSource = "test/source",
        savedAssets = { emptyList() },
        downloadAsset = { _, file ->
            file.writeText("test asset")
            com.v2ray.ang.util.HttpUtil.DownloadResult.Success
        }
    )""")
    _replace(test, """            runBlocking {
                viewModel.downloadGeoFiles(dir, 0) { remarks ->""",
             """            runBlocking {
                viewModel.reload(dir).join()
                assertEquals(3, viewModel.uiState.value.assets.size)
                val result = viewModel.downloadGeoFiles(dir, 0) { remarks ->""")
    _replace(test, """                    downloadingStates.add(viewModel.uiState.value.downloadingItem)
                }
            }""",
             """                    downloadingStates.add(viewModel.uiState.value.downloadingItem)
                }
                assertEquals(3, result.successCount)
                assertEquals(0, result.failureCount)
                assertEquals(3, dir.listFiles()?.size)
            }""")
