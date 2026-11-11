# goodTools · Release 混淆规则（S0-1）
# 实证（2026-11-11）：goodhub-mcp-plugin-core 0.1.0/0.1.1/0.2.0/0.6.0 与高德三合一 AAR
# 均未随包分发 consumer proguard 规则，应用侧必须自带 keep 兜底。
# 口径：G0 真机门通过前「只增不减」；门通过后按实际反射面逐条收窄。

# --- 通用属性：泛型签名 / 注解 / 内部类 / JNI ---
-keepattributes Signature
-keepattributes *Annotation*
-keepattributes InnerClasses,EnclosingMethod
-keepclasseswithmembernames class * { native <methods>; }

# --- 1. Binder / AIDL 跨进程契约（SDK 无 consumer rules） ---
-keep class com.zzh.goodhub.mcp.** { *; }
-dontwarn com.zzh.goodhub.mcp.**

# --- 2. Gson 与 :core 出参实体（键集与字段名是契约） ---
-keep class com.google.gson.** { *; }
-keep class * implements com.google.gson.TypeAdapterFactory { *; }
-keep class * implements com.google.gson.JsonSerializer { *; }
-keep class * implements com.google.gson.JsonDeserializer { *; }
-keep class com.goodhub.goodtools.core.** { *; }
-dontwarn com.google.gson.**

# --- 3. 高德原生 SDK（AAR 无 consumer rules，含 JNI/native） ---
# com.amap.ams.gnss.GnssSoftLocator 为 AAR 内部可选类引用，非本仓代码缺失：
# 由 R8 生成的 missing_rules.txt 实证，只对该类放宽，不放宽整个 SDK 依赖面。
-keep class com.amap.api.** { *; }
-keep class com.autonavi.** { *; }
-keep class com.loc.** { *; }
-dontwarn com.amap.ams.gnss.GnssSoftLocator
-dontwarn com.autonavi.**
-dontwarn com.loc.**

# --- 4. 序列化实体与运行时反射面 ---
-keepclassmembers,allowobfuscation class * {
    @com.google.gson.annotations.SerializedName <fields>;
}
-keep class kotlin.Metadata { *; }
-dontwarn kotlin.reflect.**

# --- 5. 清单注册的跨进程组件 ---
-keep class com.goodhub.goodtools.McpBinderService { *; }
-keep class com.goodhub.goodtools.McpForegroundService { *; }
