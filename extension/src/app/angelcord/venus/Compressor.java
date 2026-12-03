package app.angelcord.venus;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.AudioFormat;
import android.media.ExifInterface;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.net.Uri;
import android.os.Build;

import com.facebook.react.bridge.Promise;

import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;

import app.angelcord.AngelCord;

/**
 * Compress big files (ported from Venus MediaCompressor): shrinks a photo or audio file over
 * Discord's upload limit so it fits, keeping as much quality as the size allows. Videos are left
 * to Discord's own transcoder. Requests come through FileModule.removeFile ("venus-compress-v1:").
 */
final class Compressor {
    private static final String PREFIX = "venus-compress-v1:";
    private static final String DIR = "venus-compress";
    private static final Pattern JOB_ID = Pattern.compile("[A-Za-z0-9_-]{1,80}");
    private static final ConcurrentHashMap<String, AtomicBoolean> jobs = new ConcurrentHashMap<>();
    // One at a time (each job can hold a big picture in memory); an album still queues.
    private static final ThreadPoolExecutor worker = new ThreadPoolExecutor(1, 1, 30, TimeUnit.SECONDS,
            new LinkedBlockingQueue<>(64), task -> {
                Thread t = new Thread(task, "AngelCord-Compress");
                t.setDaemon(true);
                return t;
            }, new ThreadPoolExecutor.AbortPolicy());

    static {
        worker.allowCoreThreadTimeOut(true);
    }

    private Compressor() {}

    static boolean dispatch(String request, Promise promise) {
        Context context = AngelCord.context();
        if (context == null) {
            promise.reject("VENUS_COMPRESS", "unavailable");
            return true;
        }
        try {
            JSONObject command = new JSONObject(request.substring(PREFIX.length()));
            String id = command.optString("id");
            if (!JOB_ID.matcher(id).matches()) throw new IllegalArgumentException("Invalid compression job ID");
            String action = command.getString("action");
            if (action.equals("cancel")) {
                AtomicBoolean job = jobs.get(id);
                if (job != null) job.set(true);
                promise.resolve("cancelled");
            } else if (action.equals("release")) {
                File[] found = new File(context.getCacheDir(), DIR).listFiles();
                if (found != null) for (File f : found) if (f.getName().startsWith(id + ".")) f.delete();
                promise.resolve("released");
            } else if (action.equals("prepare") || action.equals("stripPhotoLocation")) {
                Uri uri = Uri.parse(command.getString("uri"));
                if (!"content".equals(uri.getScheme()) && !"file".equals(uri.getScheme()))
                    throw new IllegalArgumentException("Only local files are accepted");
                AtomicBoolean cancelled = new AtomicBoolean(false);
                if (jobs.putIfAbsent(id, cancelled) != null) throw new IllegalStateException("Compression job already exists");
                try {
                    worker.execute(() -> {
                        JSONObject result;
                        try {
                            Context app = context.getApplicationContext();
                            result = action.equals("stripPhotoLocation")
                                    ? stripPhotoLocation(app, uri, id, cancelled)
                                    : prepare(app, uri, command, id, cancelled);
                        } catch (Throwable e) {
                            // OutOfMemoryError too: left unanswered, the upload would wait forever.
                            promise.reject("VENUS_COMPRESS", e.getMessage() != null ? e.getMessage() : "Could not prepare file");
                            return;
                        } finally {
                            jobs.remove(id, cancelled);
                        }
                        promise.resolve(result.toString());
                    });
                } catch (RejectedExecutionException e) {
                    jobs.remove(id, cancelled);
                    promise.reject("VENUS_BUSY", "Compression queue is full; try again shortly");
                }
            } else {
                throw new IllegalArgumentException("Unknown compression action");
            }
        } catch (Exception e) {
            promise.reject("VENUS_COMPRESS", e.getMessage() != null ? e.getMessage() : "Invalid compression request");
        }
        return true;
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new IllegalStateException(message);
    }

    private static JSONObject prepare(Context context, Uri uri, JSONObject command, String id, AtomicBoolean cancelled)
            throws Exception {
        String kind = command.getString("kind");
        long limit = command.getLong("limit"), budget = command.getLong("budget");
        if (limit <= 0 || budget < 1 || budget > limit) throw new IllegalArgumentException("Invalid size limits");
        if (kind.equals("image")) return compressImage(context, uri, limit, budget, id, cancelled);
        if (kind.equals("audio")) return new AudioJob(context, uri, limit, budget, id, cancelled).run();
        throw new IllegalArgumentException("Unknown media kind");
    }

    private static JSONObject stripPhotoLocation(Context context, Uri uri, String id, AtomicBoolean cancelled)
            throws Exception {
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(open(context, uri), 65536))) {
            in.mark(2);
            if (in.read() != 0xff || in.read() != 0xd8) return unchanged(-1);
            in.reset();
            int orientation = orientation(context, uri);
            File target = new File(outputDirectory(context), id + ".private.jpg");
            boolean ready = false;
            try {
                try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(target), 65536))) {
                    JpegPrivacy.strip(in, out, orientation, cancelled);
                }
                check(!cancelled.get(), "Upload cancelled");
                JSONObject result = new JSONObject().put("changed", true).put("uri", Uri.fromFile(target).toString())
                        .put("size", target.length());
                ready = true;
                return result;
            } finally {
                if (!ready) target.delete();
            }
        }
    }

    private static JSONObject unchanged(long size) throws Exception {
        return new JSONObject().put("changed", false).put("size", size);
    }

    private static File outputDirectory(Context context) {
        File directory = new File(context.getCacheDir(), DIR);
        check(directory.isDirectory() || directory.mkdirs(), "Compression cache directory unavailable");
        // Files are removed when their upload ends ("release"); this sweeps what a crash left behind.
        long now = System.currentTimeMillis();
        ArrayList<File> old = new ArrayList<>();
        File[] cached = directory.listFiles();
        if (cached != null) for (File f : cached) {
            long age = now - f.lastModified();
            if (age > 6 * 3600000L) f.delete();
            else if (age > 30 * 60000L) old.add(f);
        }
        Collections.sort(old, (a, b) -> Long.compare(a.lastModified(), b.lastModified()));
        for (int i = 0; i < old.size() - 15; i++) old.get(i).delete();
        return directory;
    }

    private static long sourceSize(Context context, Uri uri) throws Exception {
        if ("file".equals(uri.getScheme())) return uri.getPath() == null ? -1 : new File(uri.getPath()).length();
        long size = -1;
        try (AssetFileDescriptor d = context.getContentResolver().openAssetFileDescriptor(uri, "r")) {
            if (d != null) size = d.getLength();
        } catch (Exception ignored) {
        }
        if (size >= 0) return size;
        try (InputStream in = context.getContentResolver().openInputStream(uri)) {
            if (in == null) return -1;
            byte[] buf = new byte[65536];
            long total = 0;
            int n;
            while ((n = in.read(buf)) >= 0) total += n;
            return total;
        }
    }

    private static InputStream open(Context context, Uri uri) throws Exception {
        InputStream in = context.getContentResolver().openInputStream(uri);
        if (in == null) throw new IllegalStateException("File is inaccessible");
        return in;
    }

    // ---- photos ----

    private static int orientation(Context context, Uri uri) {
        try (InputStream in = open(context, uri)) {
            return new ExifInterface(in).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
        } catch (Exception e) {
            return ExifInterface.ORIENTATION_NORMAL;
        }
    }

    private static Bitmap upright(Bitmap bitmap, int exif) {
        Matrix m = new Matrix();
        switch (exif) {
            case ExifInterface.ORIENTATION_ROTATE_90: m.postRotate(90f); break;
            case ExifInterface.ORIENTATION_ROTATE_180: m.postRotate(180f); break;
            case ExifInterface.ORIENTATION_ROTATE_270: m.postRotate(270f); break;
            case ExifInterface.ORIENTATION_FLIP_HORIZONTAL: m.postScale(-1f, 1f); break;
            case ExifInterface.ORIENTATION_FLIP_VERTICAL: m.postScale(1f, -1f); break;
            case ExifInterface.ORIENTATION_TRANSPOSE: m.postRotate(90f); m.postScale(-1f, 1f); break;
            case ExifInterface.ORIENTATION_TRANSVERSE: m.postRotate(270f); m.postScale(-1f, 1f); break;
            default: return bitmap;
        }
        Bitmap turned = Bitmap.createBitmap(bitmap, 0, 0, bitmap.getWidth(), bitmap.getHeight(), m, true);
        if (turned != bitmap) bitmap.recycle();
        return turned;
    }

    private static byte[] encode(Bitmap bitmap, Bitmap.CompressFormat format, int quality) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(1 << 20);
        check(bitmap.compress(format, quality, out), "Image encoder failed");
        return out.toByteArray();
    }

    /** The best encode that fits (or null), and how big the lowest allowed quality came out. */
    private static final class Fit {
        final byte[] bytes;
        final long floorSize;

        Fit(byte[] bytes, long floorSize) {
            this.bytes = bytes;
            this.floorSize = floorSize;
        }
    }

    /** Highest quality from ceiling down to floor that fits, by bisection (size only falls with quality). */
    private static Fit bestQuality(Bitmap bitmap, Bitmap.CompressFormat format, int ceiling, int floor, long budget,
                                   AtomicBoolean cancelled) {
        check(!cancelled.get(), "Compression cancelled");
        byte[] atFloor = encode(bitmap, format, floor);
        if (atFloor.length > budget) return new Fit(null, atFloor.length);
        byte[] best = atFloor;
        int low = floor + 1, high = ceiling;
        while (low <= high) {
            check(!cancelled.get(), "Compression cancelled");
            int middle = (low + high) / 2;
            byte[] bytes = encode(bitmap, format, middle);
            if (bytes.length <= budget) {
                best = bytes;
                low = middle + 1;
            } else {
                high = middle - 1;
            }
        }
        return new Fit(best, atFloor.length);
    }

    @SuppressWarnings("deprecation")
    private static JSONObject compressImage(Context context, Uri uri, long limit, long budget, String id,
                                            AtomicBoolean cancelled) throws Exception {
        check(!cancelled.get(), "Compression cancelled");
        long size = sourceSize(context, uri);
        if (size >= 0 && size <= limit) return unchanged(size);
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        try (InputStream in = open(context, uri)) {
            BitmapFactory.decodeStream(in, null, bounds);
        }
        String mime = bounds.outMimeType == null ? "" : bounds.outMimeType;
        // Animated GIFs can't be re-encoded without losing the animation.
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0 || mime.equals("image/gif")) return unchanged(size);
        // At most ~24 MP in memory.
        int sample = 1;
        while ((long) (bounds.outWidth / sample) * (bounds.outHeight / sample) > 24000000L) sample *= 2;
        BitmapFactory.Options decode = new BitmapFactory.Options();
        decode.inSampleSize = sample;
        Bitmap current;
        try (InputStream in = open(context, uri)) {
            current = BitmapFactory.decodeStream(in, null, decode);
        }
        check(current != null, "Could not read the picture");
        current = upright(current, orientation(context, uri));
        check(!cancelled.get(), "Compression cancelled");

        boolean transparent = current.hasAlpha() && (mime.equals("image/png") || mime.equals("image/webp"));
        File directory = outputDirectory(context);
        byte[] bytes = null;
        int outWidth, outHeight;
        String extension = "jpg", outMime = "image/jpeg";
        try {
            if ((transparent || mime.equals("image/png")) && Build.VERSION.SDK_INT >= 30) {
                // Pixel-exact first: lossless WebP often fits a screenshot that PNG made too big.
                byte[] lossless = encode(current, Bitmap.CompressFormat.WEBP_LOSSLESS, 100);
                if (lossless.length <= budget) {
                    bytes = lossless;
                    extension = "webp";
                    outMime = "image/webp";
                }
            }
            Bitmap.CompressFormat lossy;
            if (transparent) {
                extension = "webp";
                outMime = "image/webp";
                lossy = Build.VERSION.SDK_INT >= 30 ? Bitmap.CompressFormat.WEBP_LOSSY : Bitmap.CompressFormat.WEBP;
            } else {
                lossy = Bitmap.CompressFormat.JPEG;
            }
            if (bytes == null) {
                // Keep the picture whole while quality 88+ fits; otherwise shrink straight to the size that
                // should fit, always from the full picture so it's resampled once.
                Fit fit = bestQuality(current, lossy, 98, 88, budget, cancelled);
                bytes = fit.bytes;
                Bitmap source = current;
                double scale = 1.0;
                int tries = 0;
                while (bytes == null && tries < 6) {
                    double step = Math.sqrt((double) budget / Math.max(1L, fit.floorSize)) * 0.96;
                    scale *= Math.max(0.5, Math.min(0.95, step));
                    if (scale < 0.2) break;
                    Bitmap smaller = Bitmap.createScaledBitmap(source,
                            Math.max(1, (int) Math.round(source.getWidth() * scale)),
                            Math.max(1, (int) Math.round(source.getHeight() * scale)), true);
                    if (current != source && current != smaller) current.recycle();
                    current = smaller;
                    fit = bestQuality(current, lossy, 94, 88, budget, cancelled);
                    bytes = fit.bytes;
                    tries++;
                }
                if (current != source) source.recycle();
            }
            outWidth = current.getWidth();
            outHeight = current.getHeight();
        } finally {
            current.recycle();
        }
        if (bytes == null) return unchanged(size);
        File output = new File(directory, id + "." + extension);
        try (FileOutputStream out = new FileOutputStream(output)) {
            out.write(bytes);
        }
        return new JSONObject().put("changed", true).put("uri", Uri.fromFile(output).toString()).put("mimeType", outMime)
                .put("extension", extension).put("size", output.length()).put("width", outWidth).put("height", outHeight);
    }

    // ---- audio ----

    private static final int[] AAC_RATES = {48000, 44100, 32000, 24000, 22050, 16000, 12000, 11025, 8000};

    /** How many input frames make one output frame at a supported AAC rate, or 0. */
    private static int decimation(int rate) {
        for (int r : AAC_RATES) if (r == rate) return 1;
        for (int factor = 2; factor <= 8; factor++) {
            if (rate % factor == 0) for (int r : AAC_RATES) if (r == rate / factor) return factor;
        }
        return 0;
    }

    /** Re-encodes audio to AAC (.m4a) at the bitrate that fits the budget. */
    private static final class AudioJob {
        final Context context;
        final Uri uri;
        final long limit, budget;
        final String id;
        final AtomicBoolean cancelled;
        final long deadline = System.nanoTime() + TimeUnit.MINUTES.toNanos(15);

        MediaCodec encoder;
        MediaMuxer muxer;
        boolean encoderStarted, muxerStarted, encoderDone;
        int channels, bitrate, outRate, factor = 1, inChannels, outputTrack = -1;
        long queuedFrames;
        final MediaCodec.BufferInfo encodedInfo = new MediaCodec.BufferInfo();
        int[] carry = new int[0];
        int carryFrames;
        File output;

        AudioJob(Context context, Uri uri, long limit, long budget, String id, AtomicBoolean cancelled) {
            this.context = context;
            this.uri = uri;
            this.limit = limit;
            this.budget = budget;
            this.id = id;
            this.cancelled = cancelled;
        }

        void active() {
            check(!cancelled.get(), "Compression cancelled");
            check(System.nanoTime() < deadline, "Compression timed out");
        }

        void startEncoder(int rate) throws Exception {
            MediaFormat format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, rate, channels);
            format.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC);
            format.setInteger(MediaFormat.KEY_BIT_RATE, bitrate);
            format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 32768);
            encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC);
            encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            encoder.start();
            encoderStarted = true;
            muxer = new MediaMuxer(output.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
        }

        void drainEncoder(boolean wait) {
            if (encoder == null) return;
            while (!encoderDone) {
                active();
                int index = encoder.dequeueOutputBuffer(encodedInfo, wait ? 10000 : 0);
                if (index == MediaCodec.INFO_TRY_AGAIN_LATER) return;
                if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    check(!muxerStarted, "Encoder format changed twice");
                    outputTrack = muxer.addTrack(encoder.getOutputFormat());
                    muxer.start();
                    muxerStarted = true;
                } else if (index >= 0) {
                    try {
                        if (encodedInfo.size > 0 && (encodedInfo.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                            check(muxerStarted, "Encoder output missing format");
                            ByteBuffer buffer = encoder.getOutputBuffer(index);
                            buffer.position(encodedInfo.offset);
                            buffer.limit(encodedInfo.offset + encodedInfo.size);
                            encodedInfo.presentationTimeUs = Math.max(0L, encodedInfo.presentationTimeUs);
                            muxer.writeSampleData(outputTrack, buffer, encodedInfo);
                        }
                        if ((encodedInfo.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) encoderDone = true;
                    } finally {
                        encoder.releaseOutputBuffer(index, false);
                    }
                }
            }
        }

        void queuePcm(byte[] bytes, int length, boolean eos) {
            int position = 0;
            boolean eosSubmitted = false;
            while (position < length || (eos && !eosSubmitted)) {
                active();
                drainEncoder(false);
                int index = encoder.dequeueInputBuffer(10000);
                if (index < 0) {
                    drainEncoder(true);
                    continue;
                }
                ByteBuffer buffer = encoder.getInputBuffer(index);
                buffer.clear();
                int bytesPerFrame = 2 * channels;
                int take = (Math.min(buffer.remaining(), length - position) / bytesPerFrame) * bytesPerFrame;
                if (length > 0 && !eos) check(take > 0, "Encoder input buffer too small");
                buffer.put(bytes, position, take);
                boolean last = eos && position + take >= length;
                encoder.queueInputBuffer(index, 0, take, queuedFrames * 1000000L / outRate,
                        last ? MediaCodec.BUFFER_FLAG_END_OF_STREAM : 0);
                if (last) eosSubmitted = true;
                position += take;
                queuedFrames += take / bytesPerFrame;
                drainEncoder(false);
            }
        }

        private int sample(byte[] data, int at) {
            return (data[at] & 0xFF) | (data[at + 1] << 8);
        }

        /** Decoder output (16-bit, 1-2 channels) to encoder input: average groups down to a supported rate, fold to mono. */
        byte[] convert(byte[] data, int length) {
            int frames = length / (2 * inChannels);
            int total = carryFrames + frames;
            int groups = total / factor;
            byte[] out = new byte[groups * channels * 2];
            int written = 0;
            for (int group = 0; group < groups; group++) {
                long left = 0, right = 0;
                for (int member = 0; member < factor; member++) {
                    int frame = group * factor + member, l, r;
                    if (frame < carryFrames) {
                        l = carry[frame * inChannels];
                        r = inChannels == 2 ? carry[frame * 2 + 1] : l;
                    } else {
                        int at = (frame - carryFrames) * inChannels * 2;
                        l = sample(data, at);
                        r = inChannels == 2 ? sample(data, at + 2) : l;
                    }
                    left += l;
                    right += r;
                }
                int a = (int) (left / factor);
                if (channels == 1) {
                    if (inChannels == 2) a = (int) ((left + right) / (2L * factor));
                    out[written++] = (byte) a;
                    out[written++] = (byte) (a >> 8);
                } else {
                    int b = (int) (right / factor);
                    out[written++] = (byte) a;
                    out[written++] = (byte) (a >> 8);
                    out[written++] = (byte) b;
                    out[written++] = (byte) (b >> 8);
                }
            }
            // Frames that didn't make a whole group wait for the next buffer.
            int rest = total - groups * factor;
            int[] next = new int[rest * inChannels];
            for (int k = 0; k < rest; k++) {
                int frame = groups * factor + k;
                for (int c = 0; c < inChannels; c++) {
                    next[k * inChannels + c] = frame < carryFrames ? carry[frame * inChannels + c]
                            : sample(data, ((frame - carryFrames) * inChannels + c) * 2);
                }
            }
            carry = next;
            carryFrames = rest;
            return out;
        }

        JSONObject run() throws Exception {
            active();
            long size = sourceSize(context, uri);
            if (size >= 0 && size <= limit) return unchanged(size);
            output = new File(outputDirectory(context), id + ".m4a");
            MediaExtractor extractor = new MediaExtractor();
            MediaCodec decoder = null;
            boolean decoderStarted = false, success = false;
            try {
                extractor.setDataSource(context, uri, null);
                check(extractor.getDrmInitData() == null, "Protected audio is not supported");
                MediaCodecList codecs = new MediaCodecList(MediaCodecList.REGULAR_CODECS);
                int track = -1;
                for (int i = 0; i < extractor.getTrackCount(); i++) {
                    MediaFormat f = extractor.getTrackFormat(i);
                    String m = f.getString(MediaFormat.KEY_MIME);
                    if (m != null && m.startsWith("audio/") && codecs.findDecoderForFormat(f) != null) {
                        track = i;
                        break;
                    }
                }
                check(track >= 0, "No decodable audio track found");
                extractor.selectTrack(track);
                MediaFormat inputFormat = extractor.getTrackFormat(track);
                check(inputFormat.containsKey(MediaFormat.KEY_DURATION), "Audio length unknown");
                double seconds = inputFormat.getLong(MediaFormat.KEY_DURATION) / 1000000.0;
                check(seconds > 0.5, "Audio too short");
                // The budget less the container's overhead (about 3%).
                int available = (int) (budget * 8.0 / seconds * 0.97);
                int sourceChannels = inputFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)
                        ? inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT) : 2;
                check(sourceChannels >= 1 && sourceChannels <= 2, "More than two channels is not supported");
                // Stereo from 80 kbps up, mono below.
                channels = sourceChannels == 2 && available >= 80000 ? 2 : 1;
                inChannels = sourceChannels;
                bitrate = Math.min(available, channels == 2 ? 256000 : 160000);
                check(bitrate >= 24000, "Too long to fit");
                String mime = inputFormat.getString(MediaFormat.KEY_MIME);
                inputFormat.setInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT);
                decoder = MediaCodec.createDecoderByType(mime);
                decoder.configure(inputFormat, null, null, 0);
                decoder.start();
                decoderStarted = true;

                boolean inputDone = false, decodedDone = false;
                MediaCodec.BufferInfo decodedInfo = new MediaCodec.BufferInfo();
                while (!decodedDone) {
                    active();
                    boolean fed = false;
                    if (!inputDone) {
                        int index = decoder.dequeueInputBuffer(0);
                        if (index >= 0) {
                            ByteBuffer buffer = decoder.getInputBuffer(index);
                            buffer.clear();
                            int read = extractor.readSampleData(buffer, 0);
                            if (read < 0) {
                                decoder.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                                inputDone = true;
                            } else {
                                decoder.queueInputBuffer(index, 0, read, Math.max(0L, extractor.getSampleTime()), 0);
                                extractor.advance();
                            }
                            fed = true;
                        }
                    }
                    int index = decoder.dequeueOutputBuffer(decodedInfo, fed ? 0 : 10000);
                    if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        MediaFormat f = decoder.getOutputFormat();
                        int pcm = f.containsKey(MediaFormat.KEY_PCM_ENCODING)
                                ? f.getInteger(MediaFormat.KEY_PCM_ENCODING) : AudioFormat.ENCODING_PCM_16BIT;
                        check(pcm == AudioFormat.ENCODING_PCM_16BIT, "Unsupported sample format");
                        int rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                        int count = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                        check(count >= 1 && count <= 2, "More than two channels is not supported");
                        factor = decimation(rate);
                        check(factor > 0, "Unsupported sample rate");
                        if (outRate == 0) {
                            outRate = rate / factor;
                            inChannels = count;
                            startEncoder(outRate);
                        } else {
                            check(rate / factor == outRate && count == inChannels, "Audio layout changed");
                        }
                    } else if (index >= 0) {
                        byte[] pcmBytes = null;
                        try {
                            if (decodedInfo.size > 0 && (decodedInfo.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                                check(outRate > 0, "Decoder output missing format");
                                ByteBuffer buffer = decoder.getOutputBuffer(index).duplicate();
                                buffer.position(decodedInfo.offset);
                                buffer.limit(decodedInfo.offset + decodedInfo.size);
                                byte[] raw = new byte[decodedInfo.size];
                                buffer.get(raw);
                                pcmBytes = convert(raw, raw.length);
                            }
                            decodedDone = (decodedInfo.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                        } finally {
                            decoder.releaseOutputBuffer(index, false);
                        }
                        if (pcmBytes != null && pcmBytes.length > 0) queuePcm(pcmBytes, pcmBytes.length, false);
                    }
                    drainEncoder(false);
                }
                check(outRate > 0 && queuedFrames > 0, "Empty audio stream");
                queuePcm(new byte[0], 0, true);
                while (!encoderDone) drainEncoder(true);
                active();
                muxer.stop();
                muxerStarted = false;
                long length = output.length();
                check(length > 0, "Encoder produced an empty file");
                // Never hand back something no smaller than the original.
                if (size >= 0 && length >= size) return unchanged(size);
                success = true;
                return new JSONObject().put("changed", true).put("uri", Uri.fromFile(output).toString())
                        .put("mimeType", "audio/mp4").put("extension", "m4a").put("size", length);
            } finally {
                if (decoder != null) {
                    if (decoderStarted) try { decoder.stop(); } catch (Exception ignored) { }
                    try { decoder.release(); } catch (Exception ignored) { }
                }
                if (encoder != null) {
                    if (encoderStarted) try { encoder.stop(); } catch (Exception ignored) { }
                    try { encoder.release(); } catch (Exception ignored) { }
                }
                if (muxer != null) {
                    if (muxerStarted) try { muxer.stop(); } catch (Exception ignored) { }
                    try { muxer.release(); } catch (Exception ignored) { }
                }
                try { extractor.release(); } catch (Exception ignored) { }
                if (!success) output.delete();
            }
        }
    }
}
