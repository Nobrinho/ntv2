# Project-specific ProGuard/R8 rules.

# TDLib: a biblioteca nativa (libtdjni) cria e lê os objetos TdApi por JNI, localizando classes,
# campos e construtores pelo NOME. O app também lê TdApi.GIT_COMMIT_HASH por reflexão.
-keep class org.drinkless.tdlib.** { *; }

# Decoder FFmpeg: o JNI_OnLoad acha FfmpegAudioDecoder pelo nome (FindClass + RegisterNatives dos
# métodos nativos + growOutputBuffer) e o DefaultRenderersFactory do media3 instancia o
# FfmpegAudioRenderer por reflexão com este construtor. Os nativos do FfmpegLibrary ficam pela regra
# padrão de "native <methods>".
-keep class androidx.media3.decoder.ffmpeg.FfmpegAudioDecoder {
    native <methods>;
    java.nio.ByteBuffer growOutputBuffer(androidx.media3.decoder.SimpleDecoderOutputBuffer, int);
}
# O JNI acha growOutputBuffer pela assinatura com este nome de classe; não depender da regra implícita.
-keepnames class androidx.media3.decoder.SimpleDecoderOutputBuffer
-keep class androidx.media3.decoder.ffmpeg.FfmpegAudioRenderer {
    public <init>(android.os.Handler, androidx.media3.exoplayer.audio.AudioRendererEventListener, androidx.media3.exoplayer.audio.AudioSink);
}

# libntv2io: o símbolo JNI depende do nome da classe e do método (punch hole do disco).
-keep class com.ntv2.app.core.player.io.NativeFileIo {
    native <methods>;
}

# Cast: a classe de opções é instanciada por reflexão (nome no AndroidManifest).
-keep class com.ntv2.app.core.cast.CastOptionsProvider { public <init>(); }
