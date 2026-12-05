package tv.relay.player;

import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.ParcelFileDescriptor;
import android.os.ProxyFileDescriptorCallback;
import android.os.storage.StorageManager;
import android.system.ErrnoException;
import android.system.OsConstants;
import org.drinkless.tdlib.TdApi;
import java.io.IOException;
import java.util.List;

/** Seekable, read-only VLC input for a Telegram message. TDLib keeps ownership of its cache. */
final class TelegramMedia {
    static ParcelFileDescriptor open(Context context, Uri uri) throws IOException {
        TelegramAccount account = TelegramAccount.get(context);
        account.awaitReady();
        List<String> ids = uri.getPathSegments();
        if (!"message".equals(uri.getHost()) || ids.size() != 2) throw new IOException("Invalid Telegram message");
        TdApi.Message message = account.call(new TdApi.GetMessage(Long.parseLong(ids.get(0)), Long.parseLong(ids.get(1))));
        TdApi.File file = TelegramAccount.media(message);
        if (file == null || file.size <= 0) throw new IOException("Video unavailable");
        return descriptor(context, file.size, (offset, length) -> {
            account.call(new TdApi.DownloadFile(file.id, 32, offset, length, true));
            return account.call(new TdApi.ReadFilePart(file.id, offset, length)).data;
        });
    }

    interface Reader { byte[] read(long offset, int length) throws IOException; }

    static ParcelFileDescriptor descriptor(Context context, long size, Reader reader) throws IOException {
        HandlerThread thread = new HandlerThread("Telegram video ranges");
        thread.start();
        try {
            return context.getSystemService(StorageManager.class).openProxyFileDescriptor(
                    ParcelFileDescriptor.MODE_READ_ONLY, new ProxyFileDescriptorCallback() {
                private byte[] block;
                private long start;
                @Override public long onGetSize() { return size; }
                @Override public int onRead(long offset, int length, byte[] target) throws ErrnoException {
                    if (offset >= size || length == 0) return 0;
                    try {
                        if (block == null || offset < start || offset - start >= block.length) {
                            block = reader.read(offset, (int)Math.min(size - offset, 512 * 1024));
                            start = offset;
                        }
                        if (block == null || block.length == 0) throw new IOException("Incomplete range");
                        int at = (int)(offset - start);
                        int count = (int)Math.min(size - offset, Math.min(length, block.length - at));
                        System.arraycopy(block, at, target, 0, count);
                        return count;
                    } catch (IOException | RuntimeException e) { throw new ErrnoException("read", OsConstants.EIO); }
                }
                @Override public void onRelease() { block = null; thread.quitSafely(); }
            }, new Handler(thread.getLooper()));
        } catch (IOException | RuntimeException e) { thread.quitSafely(); throw e; }
    }
}
