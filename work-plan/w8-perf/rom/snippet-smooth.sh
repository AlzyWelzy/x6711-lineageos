# X6711: smoother scrolling. The vendor power service already raises the clocks for 0.2 s when the screen is touched, then lets
# them fall while the list is still moving. Stock's framework then asks for its "scrolling" level; LineageOS never does.
# This adds stock's own scrolling level (MTKPOWER_HINT_UX_MOVE_SCROLLING: 1.6 / 2.1 GHz floor, app clamp 25 %) to the touch hint, which the
# service releases by itself about a second after the touch. The vendor's thermal limits still win. Must run before class hal starts.
x6711_smooth() {
    [ "$1" = on ] || return 0
    f=/vendor/etc/powerscntbl.xml; b=/mnt/phh/x6711_powerscntbl.xml
    [ "$(sha256sum $f 2>/dev/null | cut -d' ' -f1)" = "6ee6be0a52f7fa78ba67184e1e09a67ffe925f2202d86bfaa3cc665d8c8a1465" ] || return 0   # only the exact stock table
    cp -a $f $b || return 0
    sed -i '/"PERF_RES_POWERHAL_TOUCH_BOOST_NOTIFY_FBC" param1="1"/a\        <data cmd="PERF_RES_CPUFREQ_MIN_CLUSTER_0" param1="1600000"></data>\n        <data cmd="PERF_RES_CPUFREQ_MIN_CLUSTER_1" param1="2100000"></data>\n        <data cmd="PERF_RES_SCHED_UCLAMP_MIN_TA" param1="25"></data>' $b
    if [ "$(sha256sum $b | cut -d' ' -f1)" = "c34d47ec1d28883bb373324555d14cccdbbd8b177722b986c1c4a2f4b3a6bf64" ]; then chcon u:object_r:vendor_configs_file:s0 $b; mount -o bind $b $f; else rm -f $b; fi
}
x6711_smooth "$(cat /metadata/phh/x6711_smooth 2>/dev/null)"
