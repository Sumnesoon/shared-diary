import com.ShareDiary.ui.ReleasePolicyKt;
import java.util.List;

class ReleasePolicyCheck {
    static int checked;
    static void expect(boolean result) {
        if (!result) throw new AssertionError("Check " + (checked + 1) + " failed");
        checked++;
    }
    static void rejects(Runnable action) {
        try { action.run(); }
        catch (IllegalStateException | IllegalArgumentException expected) { checked++; return; }
        throw new AssertionError("Inconsistent release accepted");
    }
    public static void main(String[] args) {
        expect(ReleasePolicyKt.compareRelease("2.9.9", 38, "2.9.10", 39));
        expect(ReleasePolicyKt.compareRelease("2.9.10", 39, "3.0.0", 40));
        expect(!ReleasePolicyKt.compareRelease("3.0.0", 50, "2.9.99", 49));
        expect(!ReleasePolicyKt.compareRelease("2.9.10", 39, "2.9.10", 39));
        expect(ReleasePolicyKt.compareRelease("2.9.10", 39, "2.9.10", 40));
        rejects(() -> ReleasePolicyKt.compareRelease("3.0.0", 41, "2.9.99", 42));
        expect(ReleasePolicyKt.compareRelease("2.9.10", 39, "2.9.11", 40));
        for (String source : List.of("GitHub", "Supabase")) {
            expect(ReleasePolicyKt.httpFailure(source, 403, true).equals(ReleasePolicyKt.httpFailure(source, 429, false)));
            expect(!ReleasePolicyKt.httpFailure(source, 403, false).equals(ReleasePolicyKt.httpFailure(source, 429, false)));
            expect(ReleasePolicyKt.httpFailure(source, 401, false).equals(ReleasePolicyKt.httpFailure(source, 403, false)));
            expect(!ReleasePolicyKt.httpFailure(source, 503, false).equals(ReleasePolicyKt.httpFailure(source, 404, false)));
        }
        String page = ReleasePolicyKt.RELEASES + "/tag/v2.9.10";
        String file = ReleasePolicyKt.RELEASES + "/download/v2.9.10/shared-diary-2.9.10-39.apk";
        String time = "2026-12-05T12:00:00Z";
        for (int input = 0; input < 9; input++) {
            final int fault = input;
            Runnable run = () -> expect(ReleasePolicyKt.verifyRelease("2.9.10", 39,
                fault == 1 ? "wrong" : page, "notes", "2026-12-05T12:00:00+00:00",
                fault == 2 ? "v2.9.9" : "v2.9.10", fault == 3 ? "wrong" : page,
                fault == 4 ? "different" : "notes", fault == 5 ? "2026-12-04T12:00:00Z" : time,
                fault != 6, fault == 7 ? List.of() : List.of(fault == 8 ? "other" : file),
                "2.9.9", 38).getNewer());
            if (input == 0) run.run(); else rejects(run);
        }
        expect(ReleasePolicyKt.restoredUpdateCooldown(0L, 100000L) == 0L);
        expect(ReleasePolicyKt.restoredUpdateCooldown(100000L, 100000L) == 15000L);
        expect(ReleasePolicyKt.restoredUpdateCooldown(100000L, 114999L) == 1L);
        expect(ReleasePolicyKt.restoredUpdateCooldown(100000L, 115000L) == 0L);
        expect(ReleasePolicyKt.restoredUpdateCooldown(100000L, 99000L) == 15000L);
        expect(ReleasePolicyKt.updateCooldownSeconds(15000L) == 15);
        expect(ReleasePolicyKt.updateCooldownSeconds(1L) == 1);
        expect(ReleasePolicyKt.updateCooldownSeconds(0L) == 0);
        System.out.println(checked + " release policy checks passed");
    }
}
