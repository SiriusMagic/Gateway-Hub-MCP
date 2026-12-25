# Los nombra motor.cpp.
-keep class com.zirakusa.arkaservidor.motor.Nativo { *; }
-keep class com.zirakusa.arkaservidor.motor.FalloDelMotor { *; }
-keep interface com.zirakusa.arkaservidor.motor.Oyente { *; }
-keepclassmembers class * implements com.zirakusa.arkaservidor.motor.Oyente { void trozo(byte[]); void leido(int, int); }
