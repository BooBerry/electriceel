# Add project specific ProGuard rules here.
# By default, the flags in this file are appended to flags specified
# in /usr/local/google/home/cartland/android-sdk/tools/proguard/proguard-android.txt
# You can edit the include path and order by changing the proguardFiles
# directive in build.gradle.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# Add any project specific keep options here:

# If your project uses WebView with JS, uncomment the following
# and specify the fully qualified class name to the JavaScript interface
# class:
#-keepclassmembers class fqcn.of.javascript.interface.for.webview {
#   public *;
#}

# Begin Enable minification

# Names stay as in the source: the app saves its settings under class names, and logs and diagnostics print them
-dontobfuscate

# A stack trace's class and method names are the source's, its line numbers R8's own: retrace turns them back with the build's
# mapping.txt (build/outputs/mapping/<variant>). The file's name would be the mapping's 64-character id on every frame.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
-keepattributes Signature,InnerClasses,EnclosingMethod
-keepattributes *Annotation*

# --- The app's own classes ---

# A class is never merged into another: its name is data. DataSaverBase saves the settings under getClass().getSimpleName(), so two
# merged classes would share one key and overwrite each other. The diagnostics name errors, activities and listeners the same way.
# Unused classes are still removed.
-keep,allowshrinking class com.liskovsoft.** { }
-keep,allowshrinking class * extends java.lang.Throwable { }

# Nor is a method folded into its caller: the diagnostics name the app's code by the methods of the live stack (VideoStarts, HeapContents,
# MainThreadSampler), without the lines a mapping.txt needs to tell what was folded. The player controls' too (describeControlsCaller).
# Unused methods are still removed, and the code inside is still optimized.
-keepclassmembers,allowshrinking class com.liskovsoft.**, androidx.leanback.media.** {
    <methods>;
}

# Filled by reflection, from Gson, @JsonPath and @RegExp (JsonPathTypeAdapter, RegExpTypeAdapter, GsonConverterFactory). Most of the Gson
# models have no annotation to match on, and they are all over these packages.
-keep class com.liskovsoft.youtubeapi.**, com.liskovsoft.googlecommon.**, com.liskovsoft.googleapi.** {
    <init>(...);
    <fields>;
}
# Read by reflection off the API interfaces and the models' fields
-keep @interface com.liskovsoft.googlecommon.common.converters.** { *; }

# Every string's id, by reflection (SettingsEnglishNames)
-keep class com.liskovsoft.smartyoutubetv2.common.R$string { <fields>; }

# --- Fields read and set by name (Helpers.getField, Helpers.setField) ---

-keepclassmembers class androidx.leanback.** {
    *** mTitleLineSpacing;
    *** mTitleMargin;
    *** mHeadersSupportFragment;
    *** mOnHeaderClickedListener;
    *** mWrapper;
    *** sLayoutChangeListener;
    *** mAdapterListener;
    *** mOnTouchInterceptListener;
    *** mOnKeyInterceptListener;
    *** mInputEventHandler;
    *** mInSeek;
    *** mChainedClient;
    *** mHandler;
    *** mBackgroundView;
    *** mMainFragment;
    *** mTextView;
    *** mImageView;
    *** mButton;
}
-keepclassmembers class androidx.fragment.app.Fragment { *** mChildFragmentManager; }
-keepclassmembers class androidx.preference.** { *** mStyledContext; }
-keepclassmembers class androidx.recyclerview.widget.RecyclerView$ViewHolder { *** mNestedRecyclerView; }

# LiveDashManifestParser
-keepclassmembers class com.google.android.exoplayer2.source.dash.manifest.** { <fields>; }
# TrackErrorFixer
-keepclassmembers class com.google.android.exoplayer2.source.chunk.ContainerMediaChunk { *** nextLoadPosition; }

# MainThreadRxTasks: a task's subscriber
-keepclassmembers class io.reactivex.** {
    *** decoratedRun;
    *** run;
    *** task;
    *** downstream;
    *** actual;
    *** observer;
    *** parent;
    *** onNext;
    *** onSuccess;
    *** onComplete;
    *** onError;
}

# --- Classes and methods found by name ---

# Connections
-keep,allowshrinking class com.google.android.exoplayer2.source.SingleSampleMediaPeriod$SourceLoadable { }

# AdaptiveReadTimeout tells a connection's timeout from an answer's by these methods in the stack: never inlined
-keepclassmembers,allowshrinking class okhttp3.internal.connection.** {
    *** connectTls(...);
    *** connectSocket(...);
}

# The forks of Fragment and Leanback come without the rules of the libraries' own packages
-if public class ** extends androidx.fragment.app.Fragment
-keepclasseswithmembers public class <1> {
    public <init>();
}
-keep class androidx.transition.FragmentTransitionSupport {
    public <init>();
}

# --- Libraries whose own rules are missing, or don't keep enough ---

# Made by reflection from the manifest. Their libraries' rules name only the class, which since AGP 9 no longer keeps its constructor.
-keepclassmembers class * implements com.bumptech.glide.module.GlideModule { <init>(); }
-keepclassmembers class * implements com.google.firebase.components.ComponentRegistrar { <init>(); }

# Called from native code
-keep class com.eclipsesource.v8.** { *; }

# SABR's messages: read and written by the names of their fields
-keepclassmembers class * extends com.google.protobuf.GeneratedMessageLite {
    <fields>;
}
# Their toString reads these by reflection. SabrProcessor keys its formats by FormatId's, and the errors and logs print the others.
-keepclassmembers class com.google.android.exoplayer2.source.sabr.protos.** extends com.google.protobuf.GeneratedMessageLite {
    *** get*();
    *** has*();
    void set*(***);
}

-dontwarn com.jayway.jsonpath.**
# dnsjava's Windows and JNDI lookups, never used on Android, and its build-time annotations
-dontwarn com.sun.jna.**
-dontwarn javax.naming.**
-dontwarn lombok.Generated

# End Enable minification
