# Aggressive R8 / ProGuard optimizations for APK size reduction

# Repackage all internal classes into the default root package to minimize DEX class descriptors
-repackageclasses ''

# Allow R8 to expand access modifiers for aggressive method inlining and class merging
-allowaccessmodification

# Optimization settings
-dontusemixedcaseclassnames
-overloadaggressively
-optimizationpasses 5

# Strip source file, line numbers, annotations and unused debug metadata
-renamesourcefileattribute ''
-keepattributes !SourceFile,!LineNumberTable,!LocalVariableTable,!LocalVariableTypeTable,!EnclosingMethod,!InnerClasses,!Signature,!RuntimeVisibleAnnotations,!RuntimeInvisibleAnnotations,!AnnotationDefault

# Strip logging calls
-assumenosideeffects class android.util.Log {
    public static *** d(...);
    public static *** v(...);
    public static *** i(...);
    public static *** w(...);
    public static *** e(...);
}
