"""Check both standalone Android source trees without requiring a sibling repo for a normal build."""
from pathlib import Path
import argparse
import hashlib

ROOT = Path(__file__).resolve().parents[1]
CODE = Path("app/src/main/java/com/traveler")
def sources():
    for file in sorted((ROOT / CODE / "core/media").glob("*.kt")):
        if file.stem not in {"BackupCatalog", "FolderArchive", "RoutePhotoPosition"}:
            yield file.relative_to(ROOT)
    for name in ("FilmEdit","FilmDirection","FilmOverlay","ExportPrivacy","FrameCadence","PreviewMotion",
                 "ui/FilmStudio","ui/FilmMonitor","JourneyReview","JourneyPacing","ui/ReviewPanel"):
        source = CODE / "feature/video" / (name+".kt")
        if (ROOT/source).is_file():
            yield source
    for source in ("core/update/AppUpdater.kt","core/update/UpdatePolicy.kt","feature/map/environment/RoutePack.kt",
                   "core/common/time/GeoTimezoneEngine.kt","feature/map/MapLettering.kt"):
        yield CODE / source

def main():
    cli = argparse.ArgumentParser(description=__doc__)
    cli.add_argument("sibling", type=Path)
    cli.add_argument("--export", type=Path, help="Generate a new source overlay in an empty directory")
    args = cli.parse_args()
    if args.export:
        args.export.mkdir(parents=True,exist_ok=False)
    diff = []
    files = list(sources())
    digest = hashlib.sha256()
    for path in files:
        data = (ROOT/path).read_text(encoding="utf-8-sig")
        digest.update(path.as_posix().encode()+data.encode())
        other = args.sibling/path
        if not other.is_file() or data != other.read_text(encoding="utf-8-sig"):
            diff.append(str(path))
        if args.export:
            (args.export/path).parent.mkdir(parents=True,exist_ok=True)
            (args.export/path).write_text(data,encoding="utf-8",newline="\\n")
    if diff:
        raise SystemExit("Different shared sources: "+", ".join(diff))
    print(len(files),digest.hexdigest())

if __name__ == "__main__":
    main()
