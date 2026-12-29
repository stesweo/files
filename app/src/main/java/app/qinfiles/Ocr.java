package app.qinfiles;

import android.graphics.Bitmap;

import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.latin.TextRecognizerOptions;

import java.io.File;

/** Reads the words in a picture, on the phone, and shows them. Latin script (English and the like). */
final class Ocr {
    private Ocr() {}

    static void read(Screen screen, Bitmap picture, File saveAs) {
        screen.toast("Reading...");
        TextRecognizer r = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS);
        r.process(InputImage.fromBitmap(picture, 0))
                .addOnSuccessListener(found -> {
                    r.close();
                    if (screen.isDestroyed()) return;
                    String s = found.getText();
                    if (s.isEmpty()) screen.toast("No text found");
                    else screen.textBox("Text", s, saveAs);
                })
                .addOnFailureListener(e -> {
                    r.close();
                    screen.toast("Could not read the text");
                });
    }
}
