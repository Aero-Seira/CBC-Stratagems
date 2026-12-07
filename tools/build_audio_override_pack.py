#!/usr/bin/env python3
"""Build a Minecraft 1.21.1 sound pack from personal audio and the mod's fallback sounds."""
import argparse
import json
import math
import os
from pathlib import Path
import re
import struct
import subprocess
import tempfile
import zipfile

ROOT = Path(__file__).resolve().parents[1]
TEMPLATE = ROOT / "resourcepacks/cbc_stratagems_hd2_audio_override"
ASSETS = Path("assets/cbc_stratagems")
MANIFEST = ASSETS / "sounds.json"
DEFAULT_OUTPUT = ROOT / "build/libs/cbc_stratagems-hd2-audio-override-pack.zip"
FORMATS = {".wav", ".mp3", ".ogg", ".flac", ".m4a"}
TARGET = -1.5


def match_files(folder, slots, mapping):
    if not folder.is_dir():
        raise ValueError(f"Input directory does not exist: {folder}")
    selected = {}
    if mapping:
        overrides = json.loads(mapping.read_text(encoding="utf-8"))
        if not isinstance(overrides, dict):
            raise ValueError("Map must be a JSON object from event stem to relative filename.")
        for slot, name in overrides.items():
            if slot not in slots or not isinstance(name, str) or Path(name).is_absolute():
                raise ValueError(f"Invalid map entry: {slot} = {name!r}")
            source = (folder / name).resolve()
            if not source.is_relative_to(folder) or not source.is_file() or source.suffix.lower() not in FORMATS:
                raise ValueError(f"Missing or unsupported input for {slot}: {name}")
            selected[slot] = source
    candidates = {}
    for path in sorted(folder.rglob("*")):
        if path.suffix.lower() in FORMATS and path.is_file() and path.stem.lower() in slots:
            candidates.setdefault(path.stem.lower(), []).append(path)
    for slot, paths in candidates.items():
        if slot in selected:
            continue
        if len(paths) != 1:
            names = ", ".join(str(path.relative_to(folder)) for path in paths)
            raise ValueError(f"Multiple files match {slot}: {names}. Select one with --map.")
        selected[slot] = paths[0]
    return selected


def ffmpeg(args, stats=False):
    cmd = [os.environ.get("FFMPEG", "ffmpeg"), "-nostdin", "-hide_banner", "-nostats",
           "-loglevel", "info" if stats else "error", "-xerror", "-y", *args]
    try:
        run = subprocess.run(cmd, stdout=subprocess.DEVNULL, stderr=subprocess.PIPE,
                             text=True, errors="replace", check=True)
    except FileNotFoundError as error:
        raise ValueError("FFmpeg is required. Install FFmpeg with libvorbis or set FFMPEG to its path.") from error
    except subprocess.CalledProcessError as error:
        if "Unknown encoder 'libvorbis'" in error.stderr or "Encoder 'libvorbis' not found" in error.stderr:
            raise ValueError("This FFmpeg lacks libvorbis. Set FFMPEG to a build with that encoder.") from error
        raise ValueError(f"FFmpeg failed: {error.stderr.strip()}") from error
    return run.stderr


def peak_db(path):
    report = ffmpeg(["-i", path, "-map", "0:a:0", "-af", "aformat=sample_fmts=flt,astats",
                     "-f", "null", "-"], stats=True)
    peaks = re.findall(r"Peak level dB:\s*(-?inf|[-+\d.]+)", report)
    if not peaks or "Number of samples: 0" in report:
        raise ValueError(f"No measurable audio samples in {path.name}")
    return float(peaks[-1])


def convert(source, temp):
    # Measure after the positional downmix and resample, both of which can change the peak.
    mono = temp / "mono.wav"
    ffmpeg(["-i", source, "-map", "0:a:0", "-map_metadata", "-1", "-ac", "1", "-ar", "44100",
            "-c:a", "pcm_f32le", mono])
    peak = peak_db(mono)
    gain = TARGET - peak if math.isfinite(peak) else 0
    encoded = temp / "converted.ogg"
    # Vorbis can overshoot a PCM peak. Measure the decoded result before shipping the slot.
    best_file = temp / "best.ogg"
    best_peak = -math.inf
    high_gain = low_gain = None
    for _ in range(8):
        ffmpeg(["-i", mono, "-af", f"volume={gain:.6f}dB:precision=double", "-map_metadata", "-1",
                "-c:a", "libvorbis", "-q:a", "5", encoded])
        actual = peak_db(encoded)
        if actual == -math.inf and peak == -math.inf:
            return encoded
        if not math.isfinite(actual):
            raise ValueError(f"No decoded signal after encoding {source.name}")
        if actual <= TARGET:
            if actual >= TARGET - .09:
                return encoded
            low_gain = gain
            if actual > best_peak:
                encoded.replace(best_file)
                best_peak = actual
        else:
            high_gain = gain
        if high_gain is not None and low_gain is not None:
            gain = (high_gain + low_gain) / 2
        else:
            gain += TARGET - actual - .025
    if math.isfinite(best_peak):
        return best_file
    raise ValueError(f"Could not reach {TARGET} dBFS headroom for {source.name}")


def build(args):
    folder = args.input_dir.resolve()
    slots = json.loads((TEMPLATE / MANIFEST).read_text(encoding="utf-8"))
    owners = {}
    for slot, event in slots.items():
        for voice in event["sounds"]:
            name = voice["name"] if isinstance(voice, dict) else voice
            owners.setdefault(name, set()).add(slot)
    selected = match_files(folder, slots, args.map)
    output = args.output.resolve()
    if output.suffix.lower() != ".zip":
        raise ValueError("--output must name a ZIP file.")
    output.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=output.parent) as directory:
        temp = Path(directory)
        archive = temp / "pack.zip"
        with zipfile.ZipFile(archive, "w", zipfile.ZIP_DEFLATED) as pack:
            for name in ("README.md", "pack.mcmeta"):
                pack.write(TEMPLATE / name, name)
            pack.write(ROOT / "LICENSE", "LICENSE")
            manifest = {}
            written = set()
            for slot, event in slots.items():
                if slot not in selected and args.only_provided:
                    continue
                definition = dict(event)
                if slot in selected:
                    # A personal replacement takes over the event, retaining its attenuation and preload.
                    voice = event["sounds"][0]
                    name = "cbc_stratagems:" + slot
                    if owners.get(name, set()) - {slot}:
                        name = "cbc_stratagems:personal/" + slot
                    definition["sounds"] = [dict(voice, name=name) if isinstance(voice, dict) else name]
                manifest[slot] = definition
                for voice in definition["sounds"]:
                    name = voice["name"] if isinstance(voice, dict) else voice
                    namespace, stem = name.split(":", 1)
                    if namespace != "cbc_stratagems" or not re.fullmatch(r"[a-z0-9_]+(?:/[a-z0-9_]+)*", stem):
                        raise ValueError(f"Invalid sound reference: {name}")
                    dest = ASSETS / "sounds" / (stem + ".ogg")
                    if dest in written:
                        continue
                    source = convert(selected[slot], temp) if slot in selected else TEMPLATE / dest
                    with source.open("rb") as stream:
                        header = stream.read(96)
                    ident = header.find(b"\x01vorbis")
                    if (not header.startswith(b"OggS") or ident < 0 or ident + 16 > len(header)
                            or struct.unpack_from("<IBI", header, ident + 7) != (0, 1, 44100)):
                        raise ValueError(f"Expected mono 44.1 kHz Vorbis in {source}")
                    pack.write(source, dest.as_posix())
                    written.add(dest)
            pack.writestr(MANIFEST.as_posix(), json.dumps(manifest, indent=2) + "\n")
        os.replace(archive, output)
    print(f"Built {output}")
    for slot in sorted(selected):
        print(f"  Replaced {slot} <- {selected[slot].relative_to(folder)}")
    defaults = sorted(slots.keys() - selected.keys())
    how = "inherited from lower packs/mod" if args.only_provided else "bundled originals"
    print(f"{len(selected)} replaced, {len(defaults)} defaults ({how}): {', '.join(defaults) or 'none'}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--input-dir", required=True, type=Path, help="recursively scan this folder for audio")
    parser.add_argument("--output", type=Path, default=DEFAULT_OUTPUT, help="destination ZIP")
    parser.add_argument("--map", type=Path, help='JSON object, e.g. {"impact_cluster": "effects/burst.wav"}')
    parser.add_argument("--only-provided", action="store_true", help="include only supplied slots in files and manifest")
    args = parser.parse_args()
    try:
        build(args)
    except (ValueError, OSError) as error:
        parser.exit(1, f"Audio pack: {error}\n")


if __name__ == "__main__":
    main()
