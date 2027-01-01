# --- "FM Tuner In" is listed as a fixed input, but this system has no radio app. Google Recorder takes it for a plugged-in microphone and records silence.
x6711_no_fm_input() {
    for f in /vendor/etc/audio_policy_configuration.xml /vendor/etc/audio_policy_configuration_a2dp_offload_disabled.xml /vendor/etc/audio_policy_configuration_bluetooth_legacy_hal.xml; do
        [ "$(grep -c '<item>FM Tuner In</item>' $f 2>/dev/null)" = 1 ] || continue
        b=/mnt/phh/x6711_${f##*/}; cp -a $f $b; sed -i '/<item>FM Tuner In<\/item>/d' $b
        if [ $(($(wc -l < $f) - $(wc -l < $b))) = 1 ]; then chcon u:object_r:vendor_configs_file:s0 $b; mount -o bind $b $f; else rm -f $b; fi
    done
}
x6711_no_fm_input
