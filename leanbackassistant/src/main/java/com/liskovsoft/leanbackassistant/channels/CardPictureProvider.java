package com.liskovsoft.leanbackassistant.channels;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Bitmap.CompressFormat;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.liskovsoft.sharedutils.mylogger.Log;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;

/**
 * Gives a launcher the pictures of the home screen cards that were watched, each with its bar (see CardPictures)
 */
public class CardPictureProvider extends ContentProvider {
    private static final String TAG = CardPictureProvider.class.getSimpleName();
    private static final int JPEG_QUALITY = 90;

    @Override
    public boolean onCreate() {
        return true;
    }

    @Nullable
    @Override
    public ParcelFileDescriptor openFile(@NonNull Uri uri, @NonNull String mode) throws FileNotFoundException {
        UpdateChannelsTask.onComponent("provider CardPictureProvider");

        return open(getContext(), uri, mode);
    }

    @VisibleForTesting
    static ParcelFileDescriptor open(Context context, Uri uri, String mode) throws FileNotFoundException {
        File thumbnail = "r".equals(mode) ? CardPictures.getThumbnail(context, uri) : null;

        if (thumbnail == null) {
            throw new FileNotFoundException("No picture at " + uri);
        }

        try {
            return openWithBar(context, thumbnail, CardPictures.getProgress(uri));
        } catch (IOException | RuntimeException | OutOfMemoryError e) {
            Log.e(TAG, "Can't draw the bar: " + e);
            return ParcelFileDescriptor.open(thumbnail, ParcelFileDescriptor.MODE_READ_ONLY);
        }
    }

    /**
     * A file, not a pipe: an image loader may read it twice. Deleted here: it's gone when the launcher closes it.
     */
    private static ParcelFileDescriptor openWithBar(Context context, File thumbnail, int progress) throws IOException {
        Bitmap source = BitmapFactory.decodeFile(thumbnail.getPath());

        if (source == null) {
            throw new IOException("Not an image");
        }

        Bitmap picture = ProgressPicture.create(source, progress);
        source.recycle();
        File file = CardPictures.createTempFile(context);

        try {
            try (OutputStream out = new FileOutputStream(file)) {
                if (!picture.compress(CompressFormat.JPEG, JPEG_QUALITY, out)) {
                    throw new IOException("Can't write the picture");
                }
            }

            return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
        } finally {
            picture.recycle();
            file.delete();
        }
    }

    @Override
    public String getType(@NonNull Uri uri) {
        return "image/jpeg";
    }

    @Nullable
    @Override
    public Cursor query(@NonNull Uri uri, @Nullable String[] projection, @Nullable String selection, @Nullable String[] selectionArgs,
                        @Nullable String sortOrder) {
        return null;
    }

    @Nullable
    @Override
    public Uri insert(@NonNull Uri uri, @Nullable ContentValues values) {
        return null;
    }

    @Override
    public int delete(@NonNull Uri uri, @Nullable String selection, @Nullable String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(@NonNull Uri uri, @Nullable ContentValues values, @Nullable String selection, @Nullable String[] selectionArgs) {
        return 0;
    }
}
