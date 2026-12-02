"""Short Arranger mod wordmark for ManimGL."""

import numpy as np

from manimlib import (
    DOWN, LEFT, RIGHT, UP, Dot, FadeIn, FadeOut, LaggedStart, Line,
    RoundedRectangle, Scene, ShowCreation, Text, Transform, VGroup, VMobject,
)


BACKGROUND = "#111719"
GUIDE = "#304044"
INK = "#E8F0EC"
ACCENT = "#72D9BD"
MUTED = "#93AAA6"


class DettatoLogo(Scene):
    default_camera_config = {"background_color": BACKGROUND}

    def construct(self):
        x_left = -4.25
        x_right = -1.65
        rows = [0.62, 0.30, -0.02, -0.34, -0.66]
        grid = VGroup(*[
            Line([x_left, y, 0], [x_right, y, 0], stroke_color=GUIDE, stroke_width=1.5)
            for y in rows
        ])

        def wave_point(t):
            envelope = np.sin(np.pi * t) ** 1.25
            amplitude = 0.47 * envelope * (np.sin(8 * np.pi * t) + 0.23 * np.sin(20 * np.pi * t))
            return np.array([x_left + (x_right - x_left) * t, amplitude - 0.02, 0])

        wave = VMobject(stroke_color=ACCENT, stroke_width=4)
        wave.set_points_smoothly(np.array([wave_point(t) for t in np.linspace(0, 1, 150)]))
        notes = [
            (0.05, 3, 0.48),
            (0.22, 1, 0.62),
            (0.42, 2, 0.55),
            (0.57, 0, 0.64),
            (0.77, 2, 0.44),
        ]
        seeds = [Dot(wave_point(t), radius=0.07, color=ACCENT) for t, _, _ in notes]
        bars = [
            RoundedRectangle(
                width=length, height=0.14, corner_radius=0.055,
                fill_color=ACCENT, fill_opacity=1, stroke_width=0,
            ).move_to([x_left + (x_right - x_left) * t + length / 2, rows[row], 0])
            for t, row, length in notes
        ]

        title = Text("Dettato", font="Bahnschrift", weight="BOLD", color=INK)
        title.set_height(0.94)
        subtitle = Text("AUDIO TO MIDI", font="Consolas", color=MUTED)
        subtitle.set_height(0.20)
        wordmark = VGroup(title, subtitle).arrange(DOWN, aligned_edge=LEFT, buff=0.24)
        wordmark.next_to(grid, RIGHT, buff=0.76)
        center = VGroup(grid, wordmark).get_center()
        VGroup(grid, wave, *seeds, *bars, wordmark).shift(-center)

        self.add(grid)
        self.wait(0.12)
        self.play(ShowCreation(wave), run_time=0.68)
        self.play(LaggedStart(*(FadeIn(seed, scale=0.4) for seed in seeds), lag_ratio=0.10), run_time=0.28)
        self.play(
            FadeOut(wave),
            LaggedStart(*(Transform(seed, bar) for seed, bar in zip(seeds, bars)), lag_ratio=0.12),
            FadeIn(title, shift=0.16 * RIGHT),
            run_time=0.74,
        )
        self.play(FadeIn(subtitle, shift=0.10 * UP), run_time=0.34)
        self.wait(1.34)
