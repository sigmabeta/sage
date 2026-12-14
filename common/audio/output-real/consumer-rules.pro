# libsage_audio_output.so binds to NativeAudio's external functions by name
# (Java_net_sigmabeta_sage_audio_output_real_NativeAudio_*), so neither may be renamed or removed.
-keep class net.sigmabeta.sage.audio.output.real.NativeAudio {
    native <methods>;
}
