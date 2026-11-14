package com.s24film.camera;

import java.util.ArrayList;

/** Per-editor history. Only parameter copies are retained, never image pixels. */
final class PhotoEditHistory {
    static final int CAPACITY = 50;
    private final ArrayList<DarkroomProcessor.Params> states = new ArrayList<>();
    private int cursor;
    private boolean gesture;

    PhotoEditHistory(DarkroomProcessor.Params initial) { states.add(initial.copy()); }
    boolean inGesture() { return gesture; }
    boolean canUndo() { return !gesture && cursor > 0; }
    boolean canRedo() { return !gesture && cursor + 1 < states.size(); }

    void record(DarkroomProcessor.Params current) {
        if (gesture || same(states.get(cursor), current)) return;
        while (states.size() > cursor + 1) states.remove(states.size() - 1);
        states.add(current.copy());
        if (states.size() > CAPACITY) states.remove(0);
        cursor = states.size() - 1;
    }

    void beginGesture(DarkroomProcessor.Params current) {
        endGesture(current);
        gesture = true;
    }

    // Cancellation keeps the last visible state, just like releasing the slider/drag.
    void endGesture(DarkroomProcessor.Params current) {
        gesture = false;
        record(current);
    }

    DarkroomProcessor.Params undo() {
        return canUndo() ? states.get(--cursor).copy() : null;
    }

    DarkroomProcessor.Params redo() {
        return canRedo() ? states.get(++cursor).copy() : null;
    }

    private static boolean same(DarkroomProcessor.Params a, DarkroomProcessor.Params b) {
        return a.ev == b.ev && a.contrast == b.contrast && a.sat == b.sat
            && a.warmth == b.warmth && a.tint == b.tint && a.fade == b.fade
            && a.vignette == b.vignette && a.grain == b.grain && a.mono == b.mono
            && a.rot == b.rot && a.crop == b.crop && a.depthPreset == b.depthPreset
            && a.lightX == b.lightX && a.lightY == b.lightY && a.lightZ == b.lightZ
            && a.lightEv == b.lightEv && a.rimPower == b.rimPower && a.depthArtMix == b.depthArtMix;
    }
}
