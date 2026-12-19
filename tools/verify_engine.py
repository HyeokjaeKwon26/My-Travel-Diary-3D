"""Run with the other repository root before publishing both variants."""
from pathlib import Path
import sys

def sources(root):
    module = root / "journey-engine"
    files = [module / "build.gradle.kts", *(module / "src").rglob("*")]
    return {p.relative_to(module): p.read_text(encoding="utf-8") for p in files if p.is_file()}

if __name__ == "__main__":
    left, right = sources(Path(__file__).resolve().parents[1]), sources(Path(sys.argv[1]))
    different = [str(p) for p in left.keys() | right.keys() if left.get(p) != right.get(p)]
    if len(left) < 3 or different:
        raise SystemExit("Missing or different engine files " + ", ".join(sorted(different)))
    print("Engine sources match", len(left))
