# X6711 calls: the sound driver turns the call volume (0..1) into step int(v*5)+1, so it never gets past step 6 of 15 after a
# speaker/earpiece switch. Use int(v*14)+1. Only applied when the original bytes match; the vendor partition is not modified.
x6711_call_volume() {
    f=/vendor/lib/hw/audio.primary.mt6833.so
    b=/mnt/phh/x6711_audio_primary.so
    if [ "$(dd if=$f bs=1 skip=1997620 count=4 2>/dev/null | od -An -tx1 | tr -d ' \n')" = "040ab1ee" ]; then
        cp -a $f $b
        printf '\014\012\262\356' | dd of=$b bs=1 seek=1997620 conv=notrunc 2>/dev/null
        if [ "$(dd if=$b bs=1 skip=1997620 count=4 2>/dev/null | od -An -tx1 | tr -d ' \n')" = "0c0ab2ee" ] && [ "$(stat -c %s $b)" = "$(stat -c %s $f)" ]; then
            chcon u:object_r:vendor_file:s0 $b
            mount -o bind $b $f
        fi
    fi
    # earpiece: top step 0 dB instead of -3/-4 dB (parameter sets 7, 8, 9 = earpiece narrow/wide/super-wide band)
    f=/vendor/etc/audio_param/SpeechVol_AudioParam.xml
    b=/mnt/phh/x6711_SpeechVol_AudioParam.xml
    if [ -f $f ]; then
        cp -a $f $b
        sed -i -e '/<ParamUnit param_id="7">/,/<\/ParamUnit>/s/"39,37,34,31,28,26,24,22,20,18,15,12,9,6,3"/"39,37,34,31,28,26,24,22,20,17,14,11,7,3,0"/' \
            -e '/<ParamUnit param_id="8">/,/<\/ParamUnit>/s/"39,36,33,31,29,27,25,23,21,19,16,13,10,7,4"/"39,36,33,31,29,27,25,23,21,18,15,12,8,4,0"/' \
            -e '/<ParamUnit param_id="9">/,/<\/ParamUnit>/s/"39,37,35,33,31,29,27,25,22,19,16,13,10,7,4"/"39,37,35,33,31,29,27,25,22,18,15,12,8,4,0"/' $b
        chcon u:object_r:vendor_configs_file:s0 $b
        mount -o bind $b $f
    fi
}
x6711_call_volume
