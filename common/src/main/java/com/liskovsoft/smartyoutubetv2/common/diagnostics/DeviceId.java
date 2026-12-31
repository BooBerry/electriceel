package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import android.annotation.SuppressLint;
import android.content.Context;
import android.provider.Settings;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Tells the devices of the submissions apart (see DiagnosticsReport): the same one after a reinstall or cleared app data, which only the
 * model and the dates told before. A UUID version 5 of the app's name in the namespace of Android's ID of the device, so the ID itself
 * isn't sent. Not of the MAC address: Android 11 and later don't give it to apps (see NetworkInterface#getHardwareAddress).<br/>
 * Android's ID is per signing key and user since Android 8, and a factory reset makes a new one. Read each time, not kept: a backup
 * restored on another device would bring it along.
 */
final class DeviceId {
    private static final String NAME = "org.cygnusx1.electriceel";
    /**
     * A 64-bit number, on some Androids without its leading zeros
     */
    private static final Pattern ANDROID_ID = Pattern.compile("[0-9a-fA-F]{1,16}");

    private DeviceId() {
    }

    /**
     * @return null when Android has no ID
     */
    @SuppressLint("HardwareIds")
    @Nullable
    static String get(Context context) {
        UUID id = fromAndroidId(Settings.Secure.getString(context.getContentResolver(), Settings.Secure.ANDROID_ID));

        return id != null ? id.toString() : null;
    }

    @VisibleForTesting
    @Nullable
    static UUID fromAndroidId(@Nullable String androidId) {
        if (androidId == null || !ANDROID_ID.matcher(androidId).matches()) {
            return null;
        }

        long number = new BigInteger(androidId, 16).longValue();

        // The number as the last 8 bytes of a UUID, the rest zeros
        return number != 0 ? createVersion5(new UUID(0, number), NAME) : null;
    }

    /**
     * As RFC 9562 makes it. Java has version 3 only (see UUID#nameUUIDFromBytes).
     */
    @VisibleForTesting
    static UUID createVersion5(UUID namespace, String name) {
        MessageDigest sha1;

        try {
            sha1 = MessageDigest.getInstance("SHA-1");
        } catch (NoSuchAlgorithmException e) {
            // Every Android has it
            throw new IllegalStateException(e);
        }

        sha1.update(ByteBuffer.allocate(16)
                .putLong(namespace.getMostSignificantBits())
                .putLong(namespace.getLeastSignificantBits())
                .array());
        ByteBuffer hash = ByteBuffer.wrap(sha1.digest(name.getBytes(StandardCharsets.UTF_8)));
        long most = hash.getLong() & ~0xF000L | 0x5000L;
        long least = hash.getLong() & ~(0xC0L << 56) | 0x80L << 56;

        return new UUID(most, least);
    }
}
