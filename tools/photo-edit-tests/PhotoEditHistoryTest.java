package com.s24film.camera;

/** Production history snapshots, grouping, branching and bounds without Android UI stubs. */
public final class PhotoEditHistoryTest {
    private static int checks;
    private static void check(boolean pass, String message) {
        checks++;
        if (!pass) throw new AssertionError(message);
    }
    public static void main(String[] args) throws Exception {
        DarkroomProcessor.Params initial = new DarkroomProcessor.Params();
        initial.crop = 2; initial.rot = 3; initial.depthPreset = 9; initial.lightEv = -2;
        String initialText = PhotoEditRecipe.encode(initial).toString();
        PhotoEditHistory h = new PhotoEditHistory(initial);
        check(!h.canUndo() && !h.canRedo() && h.undo() == null && h.redo() == null, "Initial history navigable");
        initial.ev = .5f;
        h.record(initial);
        initial.ev = .8f; // Mutating the caller must not mutate the .5 snapshot.
        DarkroomProcessor.Params baseline = h.undo();
        check(PhotoEditRecipe.encode(baseline).toString().equals(initialText), "Initial snapshot aliased");
        baseline.crop = 4;
        DarkroomProcessor.Params edited = h.redo();
        check(edited.ev == .5f && edited.crop == 2 && edited.rot == 3 && edited.depthPreset == 9
                && edited.lightEv == -2, "Recorded snapshot aliased or missed fields");
        edited.ev = -.8f;
        h.undo();
        check(h.redo().ev == .5f, "Returned snapshot aliased internal state");
        DarkroomProcessor.Params current = h.undo();
        h.record(current.copy());
        check(h.canRedo(), "Semantic duplicate cleared redo");
        current.ev = -.2f; h.record(current);
        check(!h.canRedo() && h.canUndo(), "New branch kept redo");

        h = new PhotoEditHistory(new DarkroomProcessor.Params());
        current = new DarkroomProcessor.Params();
        h.beginGesture(current);
        for (int i = 1; i <= 100; i++) { current.ev = i / 100f; h.record(current); }
        check(!h.canUndo() && !h.canRedo(), "Navigation enabled mid-gesture");
        h.endGesture(current);
        check(h.canUndo() && h.undo().ev == 0 && !h.canUndo(), "Slider created more than one step");
        current = h.redo();
        h.beginGesture(current);
        current.lightX = .8f; current.lightY = .2f; h.record(current);
        current.lightX = .9f; h.record(current);
        h.endGesture(current); // ACTION_CANCEL retains the visible final light position.
        DarkroomProcessor.Params beforeDrag = h.undo();
        check(beforeDrag.lightX == .5f && beforeDrag.lightY == .45f, "Light drag not grouped");
        current = h.redo();
        check(current.lightX == .9f && current.lightY == .2f, "Cancelled drag final state lost");

        // An async paste arrives after user edits: close that gesture, add paste, resume gesture.
        h.beginGesture(current);
        current.contrast = .3f; h.record(current);
        h.endGesture(current);
        DarkroomProcessor.Params style = new DarkroomProcessor.Params(); style.mono = true;
        PhotoStyle.apply(style, current); h.record(current);
        h.beginGesture(current);
        current.lightZ = .7f; h.record(current); h.endGesture(current);
        check(h.undo().lightZ == .35f, "Post-paste drag not separate");
        DarkroomProcessor.Params beforePaste = h.undo();
        check(beforePaste.contrast == .3f && !beforePaste.mono, "Paste swallowed earlier user edit");
        check(h.undo().contrast == 0, "Pre-paste slider gesture missing");

        h = new PhotoEditHistory(new DarkroomProcessor.Params());
        current = new DarkroomProcessor.Params(); current.mono = true; h.record(current);
        current = h.undo();
        h.beginGesture(current);
        current.ev = .2f; h.record(current); current.ev = 0; h.endGesture(current);
        check(h.canRedo() && !h.canUndo(), "No-op gesture cleared redo or added history");

        h = new PhotoEditHistory(new DarkroomProcessor.Params());
        current = new DarkroomProcessor.Params();
        for (int i = 1; i <= 80; i++) { current.ev = i / 100f; h.record(current); }
        int undos = 0;
        while (h.canUndo()) { current = h.undo(); undos++; }
        check(undos == PhotoEditHistory.CAPACITY - 1 && current.ev == .31f, "History capacity not bounded");
        int redos = 0;
        while (h.canRedo()) { current = h.redo(); redos++; }
        check(redos == undos && current.ev == .8f, "Bounded history redo failed");
        System.out.println("Photo history checks passed: " + checks);
    }
}
