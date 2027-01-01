# X6711: two small changes to the maker's own performance tables, each only when its word is in /metadata/phh/x6711_speed ("floor15", "floor25", "tail"). Without that file: floor15, the value that won the test on 1 Jan 2027 (late pictures while scrolling 14.1 % -> 1.9 %). "off" = nothing.
# floorNN: resting value of the processor floor for the app in front (0 -> NN %). The service writes this value back after every boost, so a plain write would be lost.
# tail: after an app start the maker's own follow-up boost (hint 30) for 1 s. On LineageOS the boost ends with the first picture; stock keeps it for 2 to 35 s.
# Only on exactly the known tables. Heat limits of the phone still win. Must run in rw-system.sh before class hal starts.
x6711_table() { # file, wanted sha256, sed program, sha256 of the result
    b=/mnt/phh/x6711_$(basename $1); [ "$(sha256sum $1 2>/dev/null | cut -d' ' -f1)" = "$2" ] || return 0
    cp -a $1 $b && sed -i "$3" $b && [ "$(sha256sum $b | cut -d' ' -f1)" = "$4" ] && chcon u:object_r:vendor_configs_file:s0 $b && mount -o bind $b $1 || rm -f $b
}
x6711_speed="$(cat /metadata/phh/x6711_speed 2>/dev/null)"; x6711_speed="${x6711_speed:-floor15}"; C=/vendor/etc/powercontable.xml; CS=d92522f1cdc9bb795f92acefcd3e649de20edbb789bfc7cb03110cc0ecd67d20
case " $x6711_speed " in
    *" floor15 "*) x6711_table $C $CS '/name="PERF_RES_SCHED_UCLAMP_MIN_TA"/,/<.CMD>/s/<DefaultValue>0</<DefaultValue>15</' fcff7252d67256c0d2b7ec138050c54eae0ecf2c4511df1001f564b554ec1a6e;;
    *" floor25 "*) x6711_table $C $CS '/name="PERF_RES_SCHED_UCLAMP_MIN_TA"/,/<.CMD>/s/<DefaultValue>0</<DefaultValue>25</' 543297986ceddaceb6fe4eabce1f5aa6da02f08f73fa91cd71bfd8c7ddbdf20b;;
esac
case " $x6711_speed " in *" tail "*) x6711_table /vendor/etc/powerscntbl.xml 6ee6be0a52f7fa78ba67184e1e09a67ffe925f2202d86bfaa3cc665d8c8a1465 '/powerhint="LAUNCH"/,/<.scenario>/s/^\( *\)<data cmd="PERF_RES_DRAM_OPP_MIN" param1="0"><.data>/&<data cmd="PERF_RES_POWER_HINT_EXT_HINT" param1="30"><\/data><data cmd="PERF_RES_POWER_HINT_EXT_HINT_HOLD_TIME" param1="1000"><\/data>/' 90381d68eb0369554f0a7606e3918a96255b2ef5b0b86501d3a1bf409abf1986;; esac
