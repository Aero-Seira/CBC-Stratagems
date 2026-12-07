"""Run with Python 3, NumPy and FFmpeg with libvorbis on PATH or in FFMPEG."""
from array import array
import json
import math
import os
from pathlib import Path
import struct
import subprocess
import sys
import tempfile
import unittest
import wave
import zipfile

import numpy as np

if __package__:
    from . import build_audio_override_pack as builder
else:
    import build_audio_override_pack as builder


def decoded(path):
    raw = subprocess.check_output([os.environ.get("FFMPEG", "ffmpeg"), "-v", "error", "-i", path,
                                  "-f", "f32le", "-"])
    return np.frombuffer(raw, dtype="<f4")


class AudioOverridePackTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.folder = self.root / "personal audio"
        self.folder.mkdir()
        self.output = self.root / "pack.zip"
        self.wav = self.folder / "eagle_flyby.WAV"
        with wave.open(str(self.wav), "wb") as wav:
            wav.setparams((2, 2, 48000, 0, "NONE", ""))
            samples = bytearray()
            for i in range(24000):
                value = int(2400 * math.sin(math.tau * 440 * i / 48000))
                samples.extend(struct.pack("<hh", value, -value // 2))
            wav.writeframes(samples)

    def run_builder(self, *extra, check=True):
        return subprocess.run([sys.executable, str(Path(builder.__file__)), "--input-dir", self.folder,
                               "--output", self.output, *extra], capture_output=True, text=True, check=check)

    def test_wav_to_normalized_positional_vorbis_with_fallbacks(self):
        self.run_builder()
        with zipfile.ZipFile(self.output) as pack:
            voice = "assets/cbc_stratagems/sounds/eagle_flyby.ogg"
            events = json.loads(pack.read(builder.MANIFEST.as_posix()))
            names = {v["name"] if isinstance(v, dict) else v for event in events.values() for v in event["sounds"]}
            self.assertEqual(len(names), sum(name.endswith(".ogg") for name in pack.namelist()))
            self.assertEqual(1, len(events["eagle_flyby"]["sounds"]))
            self.assertEqual(640, events["eagle_flyby"]["sounds"][0]["attenuation_distance"])
            self.assertEqual(8, len(events["input"]["sounds"]))
            for name in names:
                self.assertIn("assets/cbc_stratagems/sounds/" + name.split(":")[1] + ".ogg", pack.namelist())
            self.assertEqual(34, json.loads(pack.read("pack.mcmeta"))["pack"]["pack_format"])
            fallback = "assets/cbc_stratagems/sounds/" + events["railcannon_fire"]["sounds"][0]["name"].split(":")[1] + ".ogg"
            self.assertEqual((builder.ROOT / "src/main/resources" / fallback).read_bytes(), pack.read(fallback))
            ogg = pack.read(voice)
        self.assertEqual(ogg[:4], b"OggS")
        header = ogg.index(b"\x01vorbis")
        self.assertEqual((0, 1, 44100), struct.unpack_from("<IBI", ogg, header + 7))
        decoded = subprocess.run([os.environ.get("FFMPEG", "ffmpeg"), "-v", "error", "-i", "pipe:0",
                                  "-f", "f32le", "pipe:1"], input=ogg, capture_output=True, check=True)
        pcm = array("f", decoded.stdout)
        if sys.byteorder != "little":
            pcm.byteswap()
        self.assertAlmostEqual(22050, len(pcm), delta=512)
        peak = 20 * math.log10(max(map(abs, pcm)))
        self.assertLessEqual(peak, -1.499)
        self.assertGreater(peak, -1.7)

    def test_solo_silo_float_mix_and_protected_masters(self):
        for index, role in enumerate(("crack", "body", "tail")):
            stem = "sfx_solo_silo_impact_" + role
            folder = self.folder / stem
            folder.mkdir()
            # Each stem has the same tone in a different quarter-second window.
            tone = "sine=frequency=440:sample_rate=44100:duration=0.25"
            builder.ffmpeg(["-f", "lavfi", "-i", tone, "-af", f"adelay={index * 250},apad=whole_dur=0.75",
                            "-c:a", "libvorbis", folder / (stem + "_1_42.ogg")])
            (folder / (stem + "_2_unused.ogg")).write_bytes(b"unused variant")

        # The old bed outlasts all three stems. Its treble should be inaudible in the solo tail.
        builder.ffmpeg(["-f", "lavfi", "-i", "aevalsrc=0.1*sin(2*PI*80*t)+0.1*sin(2*PI*4000*t):d=2:s=44100",
                        "-c:a", "libvorbis", self.folder / "head_impact_super_heavy.ogg"])
        output = self.root / "masters"
        output.mkdir()
        protected = ("impact_heavy.ogg", "impact_fission.ogg", "impact_fusion.ogg")
        for name in protected:
            (output / name).write_bytes(b"original")
        script = builder.ROOT / "tools/generate_impact_audio.py"
        command = [sys.executable, script, "--solo-silo-sources", self.folder, "--output-dir", output]
        subprocess.run(command, check=True)
        solo = output / "impact_super_heavy.ogg"
        pcm = decoded(solo)
        self.assertAlmostEqual(2 / .92, len(pcm) / 44100, delta=.01)
        for start in (0, 11025, 22050):
            segment = pcm[start + 2205:start + 8820]
            power = abs(np.fft.rfft(segment * np.hanning(len(segment))))
            self.assertGreater(power[66], 50)  # all three first-variant 440 Hz stems
        tail = pcm[44100:88200]
        power = abs(np.fft.rfft(tail * np.hanning(len(tail))))
        self.assertGreater(power[72:76].max(), 100)
        self.assertLess(power[3670:3690].max(), .001 * power[72:76].max())
        original = solo.read_bytes()
        self.assertNotEqual(0, subprocess.run(command, capture_output=True).returncode)
        subprocess.run([sys.executable, script, "--output-dir", output], check=True, capture_output=True)
        self.assertEqual(original, solo.read_bytes())
        for name in protected:
            self.assertEqual(b"original", (output / name).read_bytes())
        heavy = builder.ROOT / "src/main/resources" / builder.ASSETS / "sounds/impact_heavy_synth.ogg"
        np.testing.assert_array_equal(decoded(heavy), decoded(output / heavy.name))

    def test_shipped_artillery_and_nuclear_masters(self):
        import hashlib
        sounds = builder.ROOT / "src/main/resources" / builder.ASSETS / "sounds"
        peaks = {"impact_heavy_synth": (-1.65, -1.50), "impact_super_heavy_silo": (-1.62, -1.50),
                 "impact_fission": (-1.65, -1.50), "impact_fusion": (-1.65, -1.50)}
        hashes = {"impact_fission": "30911e04bcfd1bcd5316299126555069ca9ffc888aba6c5315f97b5758225f09",
                  "impact_fusion": "64dfd4e16d39db22d8a768d5e5ce64aa2dbcbdcefdcee9a86e3d5f3c42d11a52"}
        for name, (low, high) in peaks.items():
            with self.subTest(name=name):
                path = sounds / (name + ".ogg")
                peak = builder.peak_db(path)
                self.assertLessEqual(peak, high)
                self.assertGreaterEqual(peak, low)
                if name in hashes:
                    self.assertEqual(hashes[name], hashlib.sha256(path.read_bytes()).hexdigest())

    def test_hd2_decoded_variants_and_incoming_alignment(self):
        assets = builder.ROOT / "src/main/resources" / builder.ASSETS
        manifest = json.loads((assets / "sounds.json").read_bytes())
        for event in ("impact_120mm", "impact_heavy", "impact_super_heavy", "impact_cluster_bomblet",
                      "impact_airburst", "orbital_airburst_incoming"):
            for voice in manifest[event]["sounds"]:
                name = voice["name"].split(":")[1]
                with self.subTest(name=name):
                    pcm = decoded(assets / "sounds" / (name + ".ogg"))
                    ceiling = -5.0 if event == "impact_cluster_bomblet" else -1.50
                    self.assertLessEqual(20 * math.log10(np.abs(pcm).max()), ceiling)
                    # At PCM16 precision both the DC component and the last 5 ms round to zero.
                    self.assertLess(abs(np.mean(pcm, dtype=np.float64)), .5 / 32768)
                    self.assertLess(np.max(np.abs(pcm[-220:])), .5 / 32768)
                    if event == "orbital_airburst_incoming":
                        window = 882  # 20 ms RMS, measured from the trimmed trigger
                        blocks = pcm[:len(pcm) // window * window].reshape(-1, window)
                        crest = (np.argmax(np.mean(blocks ** 2, axis=1)) + .5) * .02
                        self.assertGreater(np.abs(pcm[:441]).max(), .00001)
                        self.assertTrue(1.40 <= crest < 1.60, crest)

    def test_preserved_500kg_front_and_380mm_treble(self):
        sounds = builder.ROOT / "src/main/resources" / builder.ASSETS / "sounds"
        bomb = decoded(sounds / "impact_super_heavy_silo.ogg")
        for segment, low, high in ((bomb[:22050], -7.6, -6.6), (bomb[22050:88200], -12.8, -11.2)):
            self.assertTrue(low <= 10 * np.log10(np.mean(segment ** 2)) <= high)
        self.assertGreater(len(bomb), 7 * 44100)
        shell = decoded(sounds / "impact_heavy_synth.ogg")
        self.assertAlmostEqual(3.60, len(shell) / 44100, places=2)
        attack = shell[:16384] * np.hanning(16384)
        power = abs(np.fft.rfft(attack)) ** 2
        a, b, c, d = (int(f * len(attack) / 44100) for f in (20, 1200, 4000, 12000))
        total = power[a:d].sum()
        self.assertTrue(.028 <= power[b:c].sum() / total <= .042)
        self.assertLess(power[c:d].sum() / total, .0035)

    def test_hellbomb_decoded_headroom(self):
        for name in ("hellbomb_impact", "impact_fission"):
            with self.subTest(name=name):
                path = builder.ROOT / "src/main/resources" / builder.ASSETS / "sounds" / (name + ".ogg")
                self.assertLessEqual(builder.peak_db(path), builder.TARGET)

    def test_strafe_masters_have_shorter_duration_and_limited_decoded_peaks(self):
        sounds = builder.ROOT / "src/main/resources" / builder.ASSETS / "sounds"
        for suffix in ("", "_2", "_3", "_4", "_5", "_6"):
            with self.subTest(suffix=suffix):
                original = sounds / f"impact_cluster_bomblet_legacy{suffix}.ogg"
                strafe = sounds / f"impact_strafe{suffix}.ogg"

                def sample_count(path):
                    pcm = subprocess.check_output([os.environ.get("FFMPEG", "ffmpeg"), "-v", "error",
                                                   "-i", path, "-f", "f32le", "-"])
                    return len(pcm) // 4

                ratio = sample_count(strafe) / sample_count(original)
                self.assertGreaterEqual(ratio, .40)
                self.assertLessEqual(ratio, .55)
                self.assertLessEqual(builder.peak_db(strafe), -1.5)
                self.assertGreater(builder.peak_db(strafe), -1.7)

    def test_personal_step_does_not_replace_shared_legacy_input(self):
        import shutil
        shutil.copyfile(self.wav, self.folder / "input_2.wav")
        self.run_builder()
        with zipfile.ZipFile(self.output) as pack:
            manifest = json.loads(pack.read(builder.MANIFEST.as_posix()))
            legacy = manifest["input"]["sounds"][1]["name"]
            personal = manifest["input_2"]["sounds"][0]["name"]
            self.assertNotEqual(legacy, personal)
            path = builder.ASSETS / "sounds" / (legacy.split(":")[1] + ".ogg")
            self.assertEqual((builder.TEMPLATE / path).read_bytes(), pack.read(str(path)))

    def test_mapping_partial_pack_and_atomic_failure(self):
        renamed = self.folder / "clips" / "jet pass.wav"
        renamed.parent.mkdir()
        self.wav.rename(renamed)
        mapping = self.root / "map.json"
        mapping.write_text(json.dumps({"eagle_flyby": "clips/jet pass.wav"}))
        self.run_builder("--map", mapping, "--only-provided")
        with zipfile.ZipFile(self.output) as pack:
            manifest = json.loads(pack.read("assets/cbc_stratagems/sounds.json"))
            self.assertEqual(["eagle_flyby"], list(manifest))
            self.assertTrue(manifest["eagle_flyby"]["replace"])
            self.assertEqual(1, sum(name.endswith(".ogg") for name in pack.namelist()))
        previous = self.output.read_bytes()
        renamed.write_bytes(b"broken")
        self.assertNotEqual(0, self.run_builder("--map", mapping, check=False).returncode)
        self.assertEqual(previous, self.output.read_bytes())


if __name__ == "__main__":
    unittest.main()
