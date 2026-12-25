package main

import "testing"

func TestWindowSizes(t *testing.T) {
	for _, c := range []struct{ dpi, workW, workH, minW, minH, w, h int }{
		{96, 1920, 1032, 640, 520, 1280, 820},
		{144, 1920, 1008, 960, 780, 1728, 907},
		{120, 1366, 728, 800, 650, 1229, 655},
		{192, 1280, 672, 1280, 672, 1280, 672},
	} {
		minW, minH, w, h := windowSizes(c.dpi, c.workW, c.workH)
		if minW != c.minW || minH != c.minH || w != c.w || h != c.h {
			t.Errorf("windowSizes(%d, %d, %d) = %d %d %d %d", c.dpi, c.workW, c.workH, minW, minH, w, h)
		}
	}
}
