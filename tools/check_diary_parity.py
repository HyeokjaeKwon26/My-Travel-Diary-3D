"""Run with a path to the sibling checkout before releasing both Android editions."""
from pathlib import Path
import sys

FILES = ['app/src/androidTest/java/com/traveler/feature/trip/ArchiveFifteenAndroidTest.kt',
         'app/src/main/java/com/traveler/core/media/AnalysisWindow.kt',
         'app/src/main/java/com/traveler/core/media/PhotoTaste.kt',
         'app/src/main/java/com/traveler/core/media/PhotoVisualAnalyzer.kt',
         'app/src/main/java/com/traveler/core/media/PhotoVisualFeatures.kt',
         'app/src/main/java/com/traveler/core/media/SceneAnalysis.kt',
         'app/src/main/java/com/traveler/feature/atlas/AtlasScreen.kt',
         'app/src/main/java/com/traveler/feature/atlas/PublicCard.kt',
         'app/src/main/java/com/traveler/feature/atlas/PublicRoute.kt',
         'app/src/main/java/com/traveler/feature/home/MemoryQuery.kt',
         'app/src/main/java/com/traveler/feature/map/MapLettering.kt',
         'app/src/main/java/com/traveler/feature/map/ScreenRouteIndex.kt',
         'app/src/main/java/com/traveler/feature/trip/BookArchive.kt',
         'app/src/main/java/com/traveler/feature/trip/BookTools.kt',
         'app/src/main/java/com/traveler/feature/video/AutoStory.kt',
         'app/src/main/java/com/traveler/feature/video/CameraRail.kt',
         'app/src/main/java/com/traveler/feature/video/ui/FilmStudio.kt',
         'app/src/test/java/com/traveler/core/media/AdaptiveAnalysisTest.kt',
         'app/src/test/java/com/traveler/core/media/SceneAnalysisTest.kt',
         'app/src/test/java/com/traveler/feature/atlas/SafeRouteTest.kt',
         'app/src/test/java/com/traveler/feature/map/ProjectedPathTest.kt',
         'app/src/test/java/com/traveler/feature/trip/DiaryFifteenTest.kt',
         'app/src/main/java/com/traveler/core/database/dao/Daos.kt',
         'app/src/main/java/com/traveler/core/media/AutomaticBackup.kt',
         'app/src/main/java/com/traveler/core/tasks/FilmCommit.kt',
         'app/src/main/java/com/traveler/core/update/UpdateWindow.kt',
         'app/src/main/java/com/traveler/data/repository/TripRepositoryImpl.kt',
         'app/src/main/java/com/traveler/domain/repository/TripRepository.kt',
         'app/src/main/java/com/traveler/feature/home/AlbumHome.kt',
         'app/src/main/java/com/traveler/feature/home/AppInfo.kt',
         'app/src/main/java/com/traveler/feature/home/AutomaticBackupSettings.kt',
         'app/src/main/java/com/traveler/feature/home/HomeScreen.kt',
         'app/src/main/java/com/traveler/feature/home/HomeViewModel.kt',
         'app/src/main/java/com/traveler/feature/home/LibraryManagerDialog.kt',
         'app/src/main/java/com/traveler/feature/home/ResponsiveLibrary.kt',
         'app/src/main/java/com/traveler/feature/home/SearchInput.kt',
         'app/src/main/java/com/traveler/feature/home/SearchTiming.kt',
         'app/src/main/java/com/traveler/feature/home/TaskCenter.kt',
         'app/src/main/java/com/traveler/feature/home/TravelShelf.kt',
         'app/src/main/java/com/traveler/feature/home/TravelShelfScreen.kt',
         'app/src/main/java/com/traveler/feature/home/VisibleAlbums.kt',
         'app/src/main/java/com/traveler/feature/map/PlaybackControls.kt',
         'app/src/main/java/com/traveler/feature/map/environment/MapSource.kt',
         'app/src/main/java/com/traveler/feature/map/environment/VisibleRequests.kt',
         'app/src/main/java/com/traveler/feature/map/renderer/BundledBasemapCache.kt',
         'app/src/main/java/com/traveler/feature/trip/PhotoBookScreen.kt',
         'app/src/main/java/com/traveler/core/diagnostics/SessionMetrics.kt',
         'app/src/main/java/com/traveler/core/media/TravelFileProvider.kt',
         'app/src/main/res/xml/file_paths.xml',
         'app/src/main/java/com/traveler/feature/map/environment/ChartLayer.kt',
         'app/src/main/java/com/traveler/feature/map/environment/ChartPanel.kt',
         'app/src/main/java/com/traveler/feature/map/environment/ChartStore.kt',
         'app/src/main/java/com/traveler/feature/map/environment/DetailZoom.kt',
         'app/src/main/java/com/traveler/feature/map/environment/VectorInk.kt',
         'app/src/main/java/com/traveler/feature/map/environment/GeoDetail.kt',
         'app/src/main/java/com/traveler/feature/map/environment/DetailSwitch.kt',
         'app/src/main/java/com/traveler/feature/map/environment/EnvironmentRelease.kt',
         'app/src/test/java/com/traveler/feature/map/environment/ChartPlanningTest.kt',
         'app/src/main/assets/charts/index.tsv',
         'app/src/main/assets/charts/LICENSE.TXT',
         'app/src/main/assets/charts/COPYINGv3',
         'app/src/main/assets/charts/COPYING.LESSERv3',
         'app/src/main/java/com/traveler/feature/atlas/PublicAreas.kt',
         'app/src/main/java/com/traveler/feature/atlas/PublicReview.kt',
         'app/src/main/java/com/traveler/feature/atlas/Memoir.kt',
         'app/src/main/java/com/traveler/feature/atlas/Poster.kt',
         'app/src/main/java/com/traveler/feature/video/MusicCues.kt',
         'app/src/test/java/com/traveler/feature/atlas/StoryPolishTest.kt',
         'app/src/androidTest/java/com/traveler/feature/atlas/Diary55AndroidTest.kt',
         'app/src/main/java/com/traveler/core/media/PhotoHistory.kt',
         'app/src/main/java/com/traveler/core/update/AppUpdater.kt',
         'app/src/main/java/com/traveler/feature/home/LibraryIndex.kt',
         'app/src/main/java/com/traveler/feature/home/StorageShelf.kt',
         'app/src/main/java/com/traveler/core/media/TripRebuild.kt',
         'app/src/main/java/com/traveler/feature/importtrip/PhotoJourney.kt',
         'app/src/main/java/com/traveler/feature/atlas/TravelArchive.kt',
         'app/src/main/java/com/traveler/feature/atlas/ImageReel.kt',
         'app/src/main/java/com/traveler/feature/atlas/PhotoShield.kt',
         'app/src/main/java/com/traveler/feature/video/FilmEdit.kt',
         'app/src/main/java/com/traveler/feature/atlas/CollectionEditor.kt',
         'app/src/main/java/com/traveler/feature/video/FilmDirection.kt']

def shared_content(path):
    data = path.read_text(encoding="utf-8-sig")
    if path.name == "StorageShelf.kt":
        # Only 3D owns terrain tiles. Keep changes elsewhere in this dialog visible.
        data = data.replace('        "3D 지형" to File(c.filesDir,"terrain_tiles_v2").bytesUsed(),\n', '')
        data = data.replace(' 고정하지 않은 3D 지형도 정리합니다.', '')
        data = data.replace('                    com.traveler.core.terrain.JourneyTerrain.clearTemporary(c)\n', '')
    return data


def check(left, right):
    different = []
    for name in FILES:
        a, b = left / name, right / name
        if not a.is_file() or not b.is_file() or shared_content(a) != shared_content(b):
            different.append(name)
    if different:
        raise SystemExit("Check the following differences\n" + "\n".join(different))
    print(f"Matched {len(FILES)} shared files")


if __name__ == "__main__":
    check(Path(__file__).resolve().parents[1], Path(sys.argv[1]))
