#!/usr/bin/env python3
"""Offline regression checks for the Borya-derived NULL movement thresholds."""
import unittest

RUN_FROM = 10.0
BRAKE_FROM = 0.9
ARRIVAL = 0.45


def rare_response(in_lava=False, on_fire=False, drowning=False,
                  falling_into_void=False, hazard_ahead=False):
    if in_lava or on_fire or drowning or falling_into_void:
        return "EVACUATE"
    return "SLOW" if hazard_ahead else "NORMAL"


def decide(distance, has_goal=True, terrain_allows=True, special=False):
    if not has_goal or distance <= ARRIVAL or special:
        return "STOP"
    if not terrain_allows or distance <= BRAKE_FROM:
        return "WALK"
    return "RUN" if distance > RUN_FROM else "WALK"


class MovementPolicyTests(unittest.TestCase):
    def test_far_goal_runs(self):
        self.assertEqual(decide(10.01), "RUN")

    def test_run_threshold_is_not_inclusive(self):
        self.assertEqual(decide(10.0), "WALK")

    def test_braking_and_arrival(self):
        self.assertEqual(decide(0.9), "WALK")
        self.assertEqual(decide(0.45), "STOP")
        self.assertEqual(decide(0.0), "STOP")

    def test_terrain_suppresses_sprint(self):
        self.assertEqual(decide(40.0, terrain_allows=False), "WALK")

    def test_cleanup_or_special_movement_resets(self):
        self.assertEqual(decide(40.0, has_goal=False), "STOP")
        self.assertEqual(decide(40.0, special=True), "STOP")

    def test_rare_hazards_trigger_evacuation(self):
        self.assertEqual(rare_response(in_lava=True), "EVACUATE")
        self.assertEqual(rare_response(on_fire=True), "EVACUATE")
        self.assertEqual(rare_response(falling_into_void=True), "EVACUATE")

    def test_hazard_ahead_slows_without_evacuating(self):
        self.assertEqual(rare_response(hazard_ahead=True), "SLOW")
        self.assertEqual(rare_response(), "NORMAL")


if __name__ == "__main__":
    unittest.main()
