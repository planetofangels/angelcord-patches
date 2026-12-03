package app.angelcord.venus;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicBoolean;

/** Rewrites JPEG markers without decoding or recompressing the image. */
final class JpegPrivacy {
    private static final int SOI = 0xffd8;
    private static final int EOI = 0xd9;
    private static final int SOS = 0xda;

    private JpegPrivacy() {}

    static void strip(DataInputStream in, DataOutputStream out, int orientation, AtomicBoolean cancelled)
            throws IOException {
        if (in.readUnsignedShort() != SOI) throw new IOException("Invalid JPEG header");
        out.writeShort(SOI);
        boolean inScan = false;
        boolean sawScan = false;
        byte[] segment = new byte[65533];
        while (!cancelled.get()) {
            int marker = inScan ? copyScan(in, out, cancelled) : in.readUnsignedByte();
            if (!inScan) {
                if (marker != 0xff) throw new IOException("Invalid JPEG marker");
                do {
                    marker = in.readUnsignedByte();
                } while (marker == 0xff);
            }
            if (marker == EOI) {
                if (!sawScan) throw new IOException("Missing JPEG image data");
                out.writeShort(0xff00 | marker);
                return;
            }
            if (marker == 0x00 || marker == 0xd8 || marker >= 0xd0 && marker <= 0xd7)
                throw new IOException("Invalid JPEG marker");
            if (marker == 0x01) {
                out.writeShort(0xff01);
                continue;
            }
            int length = in.readUnsignedShort();
            if (length < 2) throw new IOException("Invalid JPEG segment length");
            in.readFully(segment, 0, length - 2);
            // APP1 carries EXIF and XMP. APP13 carries Photoshop/IPTC metadata.
            if (marker != 0xe1 && marker != 0xed) {
                if (marker == SOS && !sawScan && orientation >= 2 && orientation <= 8)
                    writeOrientation(out, orientation);
                out.writeShort(0xff00 | marker);
                out.writeShort(length);
                out.write(segment, 0, length - 2);
            }
            inScan = marker == SOS;
            sawScan |= inScan;
        }
        throw new IOException("Upload cancelled");
    }

    private static int copyScan(DataInputStream in, DataOutputStream out, AtomicBoolean cancelled)
            throws IOException {
        while (!cancelled.get()) {
            int b = in.readUnsignedByte();
            if (b != 0xff) {
                out.write(b);
                continue;
            }
            int marker;
            do {
                marker = in.readUnsignedByte();
            } while (marker == 0xff);
            // Byte stuffing and restart markers belong to the entropy-coded data.
            if (marker != 0 && (marker < 0xd0 || marker > 0xd7)) return marker;
            out.writeShort(0xff00 | marker);
        }
        throw new IOException("Upload cancelled");
    }

    private static void writeOrientation(DataOutputStream out, int orientation) throws IOException {
        out.writeShort(0xffe1);
        out.writeShort(34);
        out.writeBytes("Exif\0\0");
        out.writeShort(0x4d4d); // Big-endian TIFF.
        out.writeShort(42);
        out.writeInt(8); // Offset to the first IFD.
        out.writeShort(1);
        out.writeShort(0x0112); // Orientation, the only retained EXIF field.
        out.writeShort(3); // TIFF SHORT.
        out.writeInt(1);
        out.writeShort(orientation);
        out.writeShort(0);
        out.writeInt(0); // No next IFD.
    }
}
