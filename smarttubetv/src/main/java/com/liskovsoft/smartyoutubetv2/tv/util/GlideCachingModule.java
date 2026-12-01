package com.liskovsoft.smartyoutubetv2.tv.util;

import android.content.Context;

import androidx.annotation.NonNull;
import com.bumptech.glide.Glide;
import com.bumptech.glide.GlideBuilder;
import com.bumptech.glide.Registry;
import com.bumptech.glide.annotation.GlideModule;
import com.bumptech.glide.load.engine.cache.DiskCache;
import com.bumptech.glide.load.engine.cache.InternalCacheDiskCacheFactory;
import com.bumptech.glide.load.model.GlideUrl;
import com.bumptech.glide.module.AppGlideModule;
import com.liskovsoft.smartyoutubetv2.common.utils.ImageRefresh;
import com.liskovsoft.smartyoutubetv2.common.utils.Ipv6AwareUrlLoader;

import java.io.InputStream;

/**
 * https://bumptech.github.io/glide/doc/configuration.html#disk-cache<br/>
 * https://stackoverflow.com/questions/46108915/how-to-increase-the-cache-size-in-glide-android
 */
@GlideModule
public class GlideCachingModule extends AppGlideModule {
    private final static long CACHE_SIZE = 100 * 1024 * 1024; // 100 MB

    @Override
    public void applyOptions(Context context, GlideBuilder builder) {
        //if (MyApplication.from(context).isTest())
        //    return; // NOTE: StatFs will crash on robolectric.

        // Limit cache size. In its default folder, which the app's exit keeps (see ViewManager#clearCaches)
        DiskCache.Factory factory = new InternalCacheDiskCacheFactory(context, CACHE_SIZE);
        // Made by Glide when it's first used. Also the notes of the images' checks (see ImageRefresh).
        builder.setDiskCache(() -> {
            DiskCache diskCache = factory.build();
            ImageRefresh.setDiskCache(diskCache);
            return diskCache;
        });
    }

    /**
     * No IPv6 for the images either when it doesn't connect (see Ipv6AwareUrlLoader)
     */
    @Override
    public void registerComponents(@NonNull Context context, @NonNull Glide glide, @NonNull Registry registry) {
        registry.replace(GlideUrl.class, InputStream.class, new Ipv6AwareUrlLoader.Factory());
    }
}
