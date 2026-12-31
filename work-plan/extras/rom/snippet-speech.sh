# X6711: louder received voice in SIM calls. Raises only the "DL Digital Gain"
# (speech_mode_para word 7, bits 4-7) for earpiece and loudspeaker; the vendor's
# downlink limiter (-1.4 dBFS) stays on. $1 = strong (default) or moderate.
# Must run before the audio HAL starts, like x6711_call_volume.
x6711_speech_gain() {
    f=/vendor/etc/audio_param/Speech_AudioParam.xml
    b=/mnt/phh/x6711_Speech_AudioParam.xml
    p='\(<Param name="speech_mode_para" value="\(0x[0-9A-F]*,\)\{7\}\)'
    # e37/e35/enb = earpiece SWB(EVS)/WB/NB, snb/swb = speaker NB / WB+SWB(EVS)
    case "$1" in
        off) return 0 ;;
        moderate) e37=0x60 e35=0x50 enb=0x80 snb=0x80 swb=0x80
            h=e4efa3cfdbe3c30c0bec193f89df326829450884fabca7b462b60fba1278b38b ;;
        *) e37=0xA0 e35=0x80 enb=0xA0 snb=0xA0 swb=0xA0
            h=ac8846fabf142ba70b5ee66ce7fb196c403773659e0085662d81fd96ea01c95d ;;
    esac
    # only the exact stock file is touched; the line numbers below belong to it
    [ "$(sha256sum $f 2>/dev/null | cut -d' ' -f1)" = "a79dc481003502d72782549bcfbcfcb0834fe1cba0ef50b69b93a635e8698772" ] || return 0
    cp -a $f $b || return 0
    sed -i -e "32431,32470s/${p}0x0,/\\1$e37,/" \
        -e "32391,32430s/${p}0x0,/\\1$e35,/" \
        -e "4791,5390s/${p}0x50,/\\1$enb,/" \
        -e "10791,11390s/${p}0x80,/\\1$snb,/" \
        -e "11391,12590s/${p}0x50,/\\1$swb,/" $b
    if [ "$(sha256sum $b | cut -d' ' -f1)" = "$h" ]; then
        chcon u:object_r:vendor_configs_file:s0 $b
        mount -o bind $b $f
    else
        rm -f $b
    fi
}
# the owner can choose moderate or off in Settings > X6711 Extras
x6711_speech_gain "$(cat /metadata/phh/x6711_callgain 2>/dev/null)"
