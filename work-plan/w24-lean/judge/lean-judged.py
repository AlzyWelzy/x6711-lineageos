# --- lean, as judged (work-plan/w24-lean/BUILD-LIST.md). Insert directly before "# --- finish". Uses the builder's own functions.
# X6711_LEAN_SKIP replaces the default list of left-out groups; "testapex" should then stay in it.
os.environ.setdefault("X6711_LEAN_SKIP", "testapex")   # 1.2 MB is not worth touching the module service
exec(open(R + "/work-plan/w24-lean/lean-part.py").read())
if "powermon" not in SKIP:   # it reads the whole log 15 times after every start and always finds the same: mode 9 (tests/los24b-call3/live.txt). Written down once instead
    edit(SI + "/vndk.rc", (r"(?m)^[ \t]+start power_mode_monitor\n", 1), (r"(?m)^service power_mode_monitor [^\n]*\n(?:[ \t]+[^\n]*\n)+", 1)); gone(SY + "/bin/power-mode-monitor.sh")
    q_ = PE + "/build.prop"; s_ = get(q_).decode(); assert "blocked_power_modes" not in s_; put(q_, (s_.rstrip("\n") + "\npersist.sys.phh.blocked_power_modes=9\n").encode(), q_)
