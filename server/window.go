package main

// The window's sizes, in the units Windows uses at 100% scaling. They are
// multiplied by the screen's scaling, so the window is as roomy at 150% as at
// 100%. The pages reflow down to the smallest size, which is small enough to
// snap the window to half of a full HD screen at 150%.
const (
	smallestWidth, smallestHeight = 640, 520
	restoredWidth, restoredHeight = 1280, 820
)

// windowSizes gives the smallest size the window can be dragged to and the size
// it goes back to when un-maximised, in real pixels, for a screen with this
// scaling (96 is 100%) and this much room beside the taskbar.
func windowSizes(dpi, workW, workH int) (minW, minH, w, h int) {
	px := func(n int) int { return n * dpi / 96 }
	minW, minH = min(px(smallestWidth), workW), min(px(smallestHeight), workH)
	// Some desktop stays visible around it, so it looks un-maximised.
	w = max(minW, min(px(restoredWidth), workW*9/10))
	h = max(minH, min(px(restoredHeight), workH*9/10))
	return
}
