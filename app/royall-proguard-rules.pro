# libadb loads these Conscrypt entry points by class and method name at runtime.
-keep class org.conscrypt.OpenSSLProvider { *; }
-keep class org.conscrypt.Conscrypt { *; }
