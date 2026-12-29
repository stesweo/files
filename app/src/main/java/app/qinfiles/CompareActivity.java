package app.qinfiles;

import android.os.Bundle;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The differences between two folders, and copying across what one of them lacks. */
public class CompareActivity extends Pages {
    private File first, second;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        String a = getIntent().getStringExtra("first"), z = getIntent().getStringExtra("second");
        if (a == null || z == null) {
            finish();
            return;
        }
        first = new File(a);
        second = new File(z);
        compare();
    }

    private void compare() {
        Compare.Result[] out = new Compare.Result[1];
        page("Comparing", new ArrayList<>());
        work("Comparing", () -> {
            out[0] = Compare.folders(first, second);
            return null;
        }, () -> show(out[0]));
    }

    private void show(Compare.Result r) {
        List<Row> rows = new ArrayList<>();
        rows.add(new Row(r.same + " files are the same", null, null));
        section(rows, "Only in " + first.getName(), r.onlyFirst, first, second);
        section(rows, "Only in " + second.getName(), r.onlySecond, second, first);
        section(rows, "Different", r.different, first, second);
        if (r.onlyFirst.isEmpty() && r.onlySecond.isEmpty() && r.different.isEmpty()) {
            rows.add(new Row("The folders match", null, null));
        }
        page(first.getName() + " and " + second.getName(), rows);
    }

    private void section(List<Row> rows, String head, List<String> names, File from, File to) {
        if (names.isEmpty()) return;
        rows.add(new Row(head + " (" + names.size() + ")", null, null));
        for (String n : names.subList(0, Math.min(names.size(), 500))) {
            boolean differs = head.equals("Different");
            Row row = new Row(n, null, () -> {
                Map<String, Runnable> m = new LinkedHashMap<>();
                File source = new File(from, n), target = new File(to, n);
                if (!differs) {
                    m.put("Copy to " + to.getName(), () -> work("Copying", () -> {
                        File parent = target.getParentFile();
                        parent.mkdirs();
                        scan(Fs.copy(source, parent));
                        return "Copied";
                    }, this::compare));
                }
                m.put("Cancel", () -> {});
                Ui.menu(this, n, m);
            });
            rows.add(row);
        }
    }
}
