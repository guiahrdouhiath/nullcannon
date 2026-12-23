from __future__ import annotations

import contextlib
import io
import json
import tempfile
import unittest
from pathlib import Path

import civilization_manifest_validator as validator


class ValidatorTests(unittest.TestCase):
    def setUp(self) -> None:
        self.temp = tempfile.TemporaryDirectory()
        self.root = Path(self.temp.name) / "antagg"
        self.root.mkdir()

    def tearDown(self) -> None:
        self.temp.cleanup()

    @staticmethod
    def block(x: int, y: int, z: int, state: str) -> dict:
        return {"p": [x, y, z], "s": state}

    def write_civ(self, blocks: list[dict], *, extra_manifest: dict | None = None,
                  package_name: str = "wp_00000.json") -> Path:
        package = {"format_version": 1, "blocks": blocks}
        (self.root / package_name).write_text(json.dumps(package), encoding="utf-8")
        manifest = {
            "format_version": 1,
            "id": "antagg",
            "display_name": "Synthetic test",
            "packages": [package_name],
            "package_count": 1,
            "total_non_air_blocks": len(blocks),
            "material_summary": {},
        }
        if extra_manifest:
            manifest.update(extra_manifest)
        (self.root / "manifest.json").write_text(json.dumps(manifest), encoding="utf-8")
        return self.root

    def flat_house(self, *, soil_layers: int = 4, grass: bool = True,
                   lower_state: str = "minecraft:stone") -> list[dict]:
        blocks: list[dict] = []
        # Four connected structural blocks create a small, known footprint.
        for x in range(2):
            for z in range(2):
                blocks.append(self.block(x, 10, z, "minecraft:stone_bricks"))
                if grass:
                    blocks.append(self.block(x, 9, z, "minecraft:grass_block"))
                for depth in range(soil_layers):
                    y = 8 - depth if grass else 9 - depth
                    blocks.append(self.block(x, y, z, "minecraft:dirt"))
                if lower_state:
                    lower_y = 8 - soil_layers if grass else 9 - soil_layers
                    blocks.append(self.block(x, lower_y, z, lower_state))
                    blocks.append(self.block(x, lower_y - 1, z, lower_state))
        return blocks

    def call_main(self, args: list[str]) -> tuple[int, str, str]:
        out, err = io.StringIO(), io.StringIO()
        with contextlib.redirect_stdout(out), contextlib.redirect_stderr(err):
            try:
                code = validator.main(args)
            except SystemExit as exc:
                code = int(exc.code)
        return code, out.getvalue(), err.getvalue()

    def dry_run(self, *, blocks: list[dict] | None = None,
                extra_args: list[str] | None = None) -> tuple[dict, list[dict]]:
        if blocks is not None:
            self.write_civ(blocks)
        dataset = validator.load_dataset(self.root)
        args = validator._make_parser().parse_args([str(self.root), *(extra_args or [])])
        return validator.make_plan(dataset, args)

    def test_r1_high_profile_preserves_three_dirt_and_marks_deeper_natural(self) -> None:
        self.write_civ(self.flat_house())
        report, selected = self.dry_run()
        self.assertEqual(len(report["components"]), 1)
        self.assertEqual(report["components"][0]["plane_coverage"], 1.0)
        high = [c for c in report["candidates"] if c["confidence"] == "high"]
        self.assertEqual(len(high), 4)
        self.assertEqual(len(selected), 4)
        candidate = high[0]
        self.assertEqual(candidate["pad_top_y"], 8)
        self.assertEqual(candidate["pad_bottom_y"], 6)
        self.assertEqual(candidate["cut_from_y"], 5)
        self.assertTrue(all(entry["p"][1] < 6 for entry in candidate["removals"]))
        self.assertEqual(len(candidate["removals"]), 3)

    def test_r2_medium_profile_is_reported_but_not_selected_by_default(self) -> None:
        self.write_civ(self.flat_house(grass=False, soil_layers=4))
        report, selected_high = self.dry_run()
        self.assertTrue(report["candidates"])
        self.assertTrue(all(c["confidence"] == "medium" for c in report["candidates"]))
        self.assertEqual(selected_high, [])
        _, selected_medium = self.dry_run(extra_args=["--min-column-confidence", "medium"])
        self.assertEqual(len(selected_medium), 4)

    def test_r2b_grass_over_two_dirt_layers_is_not_a_medium_candidate(self) -> None:
        self.write_civ(self.flat_house(grass=True, soil_layers=2))
        report, selected = self.dry_run(extra_args=["--min-column-confidence", "medium"])
        self.assertFalse(report["candidates"])
        self.assertEqual(selected, [])
        self.assertEqual(
            sum(item["reason"] == "grass_over_fewer_than_three_dirt_layers" for item in report["diagnostics"]),
            4,
        )

    def test_r3_single_dirt_layer_is_low_diagnostic_only(self) -> None:
        self.write_civ(self.flat_house(grass=False, soil_layers=1))
        report, selected = self.dry_run()
        self.assertEqual(selected, [])
        self.assertTrue(any(item["reason"] == "thin_soil_run" for item in report["diagnostics"]))
        self.assertFalse(report["candidates"])

    def test_r4_partial_surface_coverage_obeys_building_threshold(self) -> None:
        blocks = []
        for x in range(2):
            for z in range(2):
                blocks.append(self.block(x, 10, z, "minecraft:stone_bricks"))
                if (x, z) in {(0, 0), (1, 0)}:
                    blocks += [self.block(x, 9, z, "minecraft:grass_block")]
                    blocks += [self.block(x, 8, z, "minecraft:dirt"), self.block(x, 7, z, "minecraft:dirt"),
                               self.block(x, 6, z, "minecraft:dirt"), self.block(x, 5, z, "minecraft:stone")]
        self.write_civ(blocks)
        report, selected = self.dry_run()
        self.assertEqual(report["components"][0]["plane_coverage"], 0.5)
        self.assertEqual(len(selected), 2)
        _, thresholded = self.dry_run(extra_args=["--min-plane-coverage", "0.75"])
        self.assertEqual(thresholded, [])

    def test_r5_structural_block_below_pad_blocks_that_column(self) -> None:
        blocks = self.flat_house()
        blocks = [entry for entry in blocks if entry["p"] != [0, 4, 0]]
        blocks.append(self.block(0, 4, 0, "minecraft:stone_bricks"))
        self.write_civ(blocks)
        report, _ = self.dry_run()
        column = next(c for c in report["candidates"] if c["column"] == [0, 0])
        self.assertEqual(column["blocked_reason"], "structure_below_pad")
        self.assertFalse(column["eligible_by_threshold"])
        self.assertTrue(column["protected_below_pad"])

    def test_r6_all_dirt_structure_has_no_confident_structural_anchor(self) -> None:
        blocks = [self.block(x, 10, z, "minecraft:dirt") for x in range(2) for z in range(2)]
        blocks += [self.block(x, y, z, "minecraft:dirt") for x in range(2) for z in range(2) for y in range(9, 5, -1)]
        self.write_civ(blocks)
        report, selected = self.dry_run()
        self.assertFalse(report["components"])
        self.assertEqual(selected, [])

    def test_r7_clean_structure_has_no_cut_candidates(self) -> None:
        self.write_civ([self.block(x, 10, z, "minecraft:stone_bricks") for x in range(2) for z in range(2)])
        report, selected = self.dry_run()
        self.assertFalse(report["candidates"])
        self.assertEqual(selected, [])
        self.assertTrue(any(item["reason"] == "no_terrain_profile" for item in report["diagnostics"]))

    def test_r8_apply_requires_exact_plan_and_updates_manifest_and_backup(self) -> None:
        self.write_civ(self.flat_house())
        report, selected = self.dry_run()
        plan_id = report["plan_id"]
        code, stdout, stderr = self.call_main([
            str(self.root), "--apply", "--confirm", plan_id, "--accept-provisional"
        ])
        self.assertEqual(code, 0, stderr)
        self.assertIn("Applied plan", stdout)
        manifest = json.loads((self.root / "manifest.json").read_text())
        package = json.loads((self.root / "wp_00000.json").read_text())
        self.assertEqual(manifest["total_non_air_blocks"], len(package["blocks"]))
        self.assertEqual(len(package["blocks"]), len(self.flat_house()) - 12)
        backups = list((self.root / ".backup").glob("*"))
        self.assertEqual(len(backups), 1)
        self.assertTrue((backups[0] / "manifest.json").is_file())
        self.assertTrue((backups[0] / "wp_00000.json").is_file())
        log = json.loads((backups[0] / "apply_log.json").read_text())
        self.assertEqual(log["plan_id"], plan_id)
        self.assertEqual(log["removed_records"], 12)

    def test_r9_changed_input_invalidates_old_plan(self) -> None:
        self.write_civ(self.flat_house())
        report, _ = self.dry_run()
        manifest = json.loads((self.root / "manifest.json").read_text())
        manifest["display_name"] = "Changed after dry-run"
        (self.root / "manifest.json").write_text(json.dumps(manifest))
        code, _, stderr = self.call_main([
            str(self.root), "--apply", "--confirm", report["plan_id"], "--accept-provisional"
        ])
        self.assertEqual(code, 2)
        self.assertIn("stale_plan", stderr)

    def test_r10_apply_without_confirm_is_refused(self) -> None:
        self.write_civ(self.flat_house())
        code, _, stderr = self.call_main([str(self.root), "--apply", "--accept-provisional"])
        self.assertEqual(code, 2)
        self.assertIn("requires --confirm", stderr)

    def test_r11_apply_without_accept_provisional_is_refused(self) -> None:
        self.write_civ(self.flat_house())
        report, _ = self.dry_run()
        code, _, stderr = self.call_main([str(self.root), "--apply", "--confirm", report["plan_id"]])
        self.assertEqual(code, 2)
        self.assertIn("requires --accept-provisional", stderr)

    def test_r12_overlapping_profiles_require_explicit_candidate_selection(self) -> None:
        blocks = [self.block(x, 10, z, "minecraft:stone_bricks") for x in range(2) for z in range(2)]
        for x in range(2):
            for z in range(2):
                blocks += [self.block(x, 9, z, "minecraft:grass_block")]
                blocks += [self.block(x, 8, z, "minecraft:dirt"), self.block(x, 7, z, "minecraft:dirt"),
                           self.block(x, 6, z, "minecraft:dirt"), self.block(x, 3, z, "minecraft:grass_block"),
                           self.block(x, 2, z, "minecraft:dirt"), self.block(x, 1, z, "minecraft:dirt"),
                           self.block(x, 0, z, "minecraft:dirt")]
        self.write_civ(blocks)
        report, _ = self.dry_run()
        top = next(c for c in report["candidates"] if c["column"] == [0, 0] and c["anchor_gy"] == 9)
        self.assertTrue(top["overlap_with"])
        code, _, stderr = self.call_main([
            str(self.root), "--apply", "--confirm", report["plan_id"], "--accept-provisional"
        ])
        self.assertEqual(code, 2)
        self.assertIn("choose one explicitly", stderr)
        # A fresh, candidate-filtered plan permits the user's explicit choice.
        selected_report, selected = self.dry_run(extra_args=["--candidate-id", top["candidate_id"]])
        self.assertEqual(len(selected), 1)
        code, _, stderr = self.call_main([
            str(self.root), "--candidate-id", top["candidate_id"], "--apply", "--confirm",
            selected_report["plan_id"], "--accept-provisional"
        ])
        self.assertEqual(code, 0, stderr)

    def test_r13_unknown_modded_state_is_reported_and_blocks_cut(self) -> None:
        blocks = self.flat_house()
        blocks = [self.block(*entry["p"], "modded:unknown_block") if entry["p"] == [0, 4, 0] else entry for entry in blocks]
        self.write_civ(blocks)
        report, _ = self.dry_run()
        self.assertIn("modded:unknown_block", report["unknown_states"])
        candidate = next(c for c in report["candidates"] if c["column"] == [0, 0])
        self.assertEqual(candidate["blocked_reason"], "unknown_state_below_pad")
        self.assertFalse(candidate["eligible_by_threshold"])

    def test_r14_liquids_are_listed_separately_and_candidate_only(self) -> None:
        blocks = self.flat_house()
        blocks = [self.block(*entry["p"], "minecraft:water[level=0]") if entry["p"] == [0, 4, 0] else entry for entry in blocks]
        self.write_civ(blocks)
        report, _ = self.dry_run()
        self.assertEqual(len(report["liquids"]), 1)
        candidate = next(c for c in report["candidates"] if c["column"] == [0, 0])
        self.assertTrue(any(entry["s"] == "minecraft:water[level=0]" for entry in candidate["removals"]))

    def test_r15_missing_package_fails_closed(self) -> None:
        self.write_civ(self.flat_house())
        (self.root / "wp_00000.json").unlink()
        with self.assertRaisesRegex(validator.ValidationError, "missing"):
            validator.load_dataset(self.root)

    def test_r16_duplicate_positions_fail_closed(self) -> None:
        blocks = self.flat_house()
        blocks.append(dict(blocks[0]))
        self.write_civ(blocks)
        with self.assertRaisesRegex(validator.ValidationError, "duplicate block position"):
            validator.load_dataset(self.root)

    def test_r17_package_block_limit_is_enforced(self) -> None:
        self.write_civ(self.flat_house())
        with self.assertRaisesRegex(validator.ValidationError, "limit is"):
            validator.load_dataset(self.root, max_package_blocks=3)

    def test_r18_applied_manifest_is_idempotent_on_second_analysis(self) -> None:
        self.write_civ(self.flat_house())
        report, _ = self.dry_run()
        code, _, stderr = self.call_main([
            str(self.root), "--apply", "--confirm", report["plan_id"], "--accept-provisional"
        ])
        self.assertEqual(code, 0, stderr)
        second, selected = self.dry_run()
        self.assertFalse(selected)
        self.assertFalse(any(candidate["removals"] for candidate in second["candidates"]))

    def test_r19_manifest_summary_mismatch_fails_closed(self) -> None:
        self.write_civ(self.flat_house(), extra_manifest={"total_non_air_blocks": 999})
        with self.assertRaisesRegex(validator.ValidationError, "but packages contain"):
            validator.load_dataset(self.root)

    def test_r20_report_cannot_overwrite_manifest(self) -> None:
        self.write_civ(self.flat_house())
        code, _, stderr = self.call_main([str(self.root), "--report", str(self.root / "manifest.json")])
        self.assertEqual(code, 2)
        self.assertIn("must not overwrite", stderr)

    def test_r21_plan_id_changes_when_parameters_change(self) -> None:
        self.write_civ(self.flat_house())
        first, _ = self.dry_run()
        second, _ = self.dry_run(extra_args=["--contact-tolerance", "1"])
        self.assertNotEqual(first["plan_id"], second["plan_id"])

    def test_r22_package_symlink_is_refused(self) -> None:
        self.write_civ(self.flat_house())
        outside = self.root.parent / "outside.json"
        outside.write_text((self.root / "wp_00000.json").read_text())
        (self.root / "wp_00000.json").unlink()
        (self.root / "wp_00000.json").symlink_to(outside)
        with self.assertRaisesRegex(validator.ValidationError, "symlink package"):
            validator.load_dataset(self.root)

    def test_r23_inconsistent_package_count_is_refused(self) -> None:
        self.write_civ(self.flat_house(), extra_manifest={"package_count": 2})
        with self.assertRaisesRegex(validator.ValidationError, "package_count"):
            validator.load_dataset(self.root)


if __name__ == "__main__":
    unittest.main()
