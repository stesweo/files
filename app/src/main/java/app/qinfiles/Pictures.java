package app.qinfiles;

import android.content.ContentResolver;
import android.graphics.Bitmap;
import android.graphics.ImageDecoder;
import android.net.Uri;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;

/** Loading and saving bitmaps. */
final class Pictures {
    private Pictures() {}

    /** A bitmap that can be drawn on, no longer than [max] on its long side, the right way up. */
    static Bitmap load(ImageDecoder.Source source, int max) throws IOException {
        return ImageDecoder.decodeBitmap(source, (dec, info, src) -> {
            dec.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
            dec.setMutableRequired(true);
            int big = Math.max(info.getSize().getWidth(), info.getSize().getHeight());
            if (big > max) {
                float s = (float) max / big;
                dec.setTargetSize(Math.max(1, Math.round(info.getSize().getWidth() * s)),
                        Math.max(1, Math.round(info.getSize().getHeight() * s)));
            }
        });
    }

    static Bitmap load(File f, int max) throws IOException {
        return load(ImageDecoder.createSource(f), max);
    }

    static Bitmap load(ContentResolver r, Uri u, int max) throws IOException {
        return load(ImageDecoder.createSource(r, u), max);
    }

    /** The format follows the name: png and webp keep transparency, everything else is JPEG. */
    static void save(Bitmap b, File to) throws IOException {
        String e = Fs.ext(to.getName());
        Bitmap.CompressFormat f = e.equals("png") ? Bitmap.CompressFormat.PNG
                : e.equals("webp") ? Bitmap.CompressFormat.WEBP_LOSSY : Bitmap.CompressFormat.JPEG;
        try (OutputStream out = new FileOutputStream(to)) {
            if (!b.compress(f, 92, out)) throw new IOException("Could not save the picture");
        }
    }
}
