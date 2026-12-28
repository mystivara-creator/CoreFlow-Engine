#!/system/bin/sh
# CoreFlow Engine — Evergreen Sovereign Preflight, Conflict Gate & Atomic Upgrade Installer.
# Strictly zero kernel/sysfs/SELinux mutation during install; all runtime calibration and
# hardware orchestration are owned exclusively by coreflowd.

PATH="/system/bin:/system/xbin:/sbin:/vendor/bin:$PATH"
export PATH
umask 077

# ---------------------------------------------------------------------------
# UI, Logging & POSIX Helpers (Toybox / BusyBox / mksh safe)
# ---------------------------------------------------------------------------
ui() {
    if command -v ui_print >/dev/null 2>&1; then
        ui_print "$1"
    else
        echo "$1"
    fi
}

die() {
    ui ""
    ui "  [FAIL] $1"
    if command -v abort >/dev/null 2>&1; then
        abort "! $1"
    fi
    exit 1
}

report() {
    PREFLIGHT_REPORT="$PREFLIGHT_REPORT
$1"
}

step() {
    ui ""
    ui "── $1 ──"
    PREFLIGHT_REPORT="$PREFLIGHT_REPORT

=== $1 ==="
}

log_item() {
    printf '  [%-7s] %s\n' "$1" "$2" | while IFS= read -r LINE; do
        ui "$LINE"
    done
    report "[$1] $2"
}

get_prop() {
    if command -v getprop >/dev/null 2>&1; then
        getprop "$1" 2>/dev/null || true
    fi
}

prop_value() {
    # Reads key=value from a module.prop file safely (set -e safe)
    if [ -r "$1" ] && [ ! -L "$1" ]; then
        awk -F= -v k="$2" '$1 == k { sub(/^[^=]*=/, ""); print; exit }' "$1" 2>/dev/null || true
    fi
}

is_numeric() {
    case "$1" in
        ''|*[!0-9]*) return 1 ;;
        *) return 0 ;;
    esac
}

json_str() {
    printf '%s' "$1" | sed -n "s/.*\"$2\":\"\([^\"]*\)\".*/\1/p" | head -n 1 || true
}

json_val() {
    printf '%s' "$1" | sed -n "s/.*\"$2\":\([^,}]*\).*/\1/p" | head -n 1 | tr -d ' "' || true
}

bytes_to_gb() {
    is_numeric "$1" || { echo "0.0"; return 0; }
    awk -v b="$1" 'BEGIN { printf "%.1f", b / 1073741824.0 }'
}

sha256_short() {
    if command -v sha256sum >/dev/null 2>&1; then
        sha256sum "$1" 2>/dev/null | awk '{print substr($1,1,16)}'
    elif command -v toybox >/dev/null 2>&1; then
        toybox sha256sum "$1" 2>/dev/null | awk '{print substr($1,1,16)}'
    else
        echo "unavailable"
    fi
}

# ---------------------------------------------------------------------------
# Atomic Staging & Permission Helpers
# ---------------------------------------------------------------------------
stage_and_replace() {
    SRC="$1"
    DST="$2"
    MODE="$3"

    [ -f "$SRC" ] && [ ! -L "$SRC" ] || return 1
    mkdir -p "$(dirname "$DST")" || return 1

    TMP_DST="$DST.stage.$$"
    rm -f "$TMP_DST"
    if cp -f "$SRC" "$TMP_DST" &&
       chmod "$MODE" "$TMP_DST" &&
       { chown 0:0 "$TMP_DST" 2>/dev/null || true; } &&
       mv -f "$TMP_DST" "$DST"; then
        return 0
    fi

    rm -f "$TMP_DST"
    return 1
}

stage_optional() {
    [ -f "$1" ] || return 0
    stage_and_replace "$1" "$2" "$3"
}

set_file_perm() {
    FILE="$1"
    MODE="$2"
    [ -f "$FILE" ] || return 0
    if command -v set_perm >/dev/null 2>&1; then
        set_perm "$FILE" 0 0 "$MODE"
    else
        chown 0:0 "$FILE" 2>/dev/null || return 1
        chmod "$MODE" "$FILE"
    fi
}

set_webroot_perm() {
    [ -d "$1" ] || return 0
    if command -v set_perm_recursive >/dev/null 2>&1; then
        set_perm_recursive "$1" 0 0 0755 0644
    else
        chown -R 0:0 "$1" 2>/dev/null || return 1
        find "$1" -type d -exec chmod 0755 {} + 2>/dev/null || true
        find "$1" -type f -exec chmod 0644 {} + 2>/dev/null || true
    fi
}

# ---------------------------------------------------------------------------
# Read-Only Environment & Conflict Detection
# ---------------------------------------------------------------------------
detect_root_manager() {
    if [ -n "${KSU:-}" ] || [ -n "${KSU_VER_CODE:-}" ] ||
       [ -d /data/adb/ksu ] || [ -x /data/adb/ksud ]; then
        if [ -n "${KSU_VER:-}" ]; then
            ROOT_MANAGER="KernelSU ($KSU_VER)"
        elif [ -n "${KSU_VER_CODE:-}" ]; then
            ROOT_MANAGER="KernelSU (code $KSU_VER_CODE)"
        else
            ROOT_MANAGER="KernelSU / KernelSU Next"
        fi
    elif [ -n "${APATCH:-}" ] || [ -n "${APATCH_VER_CODE:-}" ] ||
         [ -d /data/adb/ap ] || [ -x /data/adb/apd ]; then
        if [ -n "${APATCH_VER:-}" ]; then
            ROOT_MANAGER="APatch ($APATCH_VER)"
        else
            ROOT_MANAGER="APatch"
        fi
    elif [ -n "${MAGISK_VER_CODE:-}" ] || [ -d /data/adb/magisk ] ||
         [ -x /data/adb/magisk/magisk32 ] || [ -x /sbin/.magisk/magisk ]; then
        if [ -n "${MAGISK_VER:-}" ]; then
            ROOT_MANAGER="Magisk ($MAGISK_VER)"
        else
            ROOT_MANAGER="Magisk"
        fi
    elif [ -n "${BOOTMODE:-}" ] || [ -n "${MODPATH:-}" ]; then
        ROOT_MANAGER="Root-manager installer"
    else
        ROOT_MANAGER="Unknown"
    fi
}

count_thermal_zones() {
    COUNT=0
    for ZONE in /sys/class/thermal/thermal_zone*; do
        if [ -d "$ZONE" ] && [ -r "$ZONE/temp" ]; then
            COUNT=$((COUNT + 1))
        fi
    done
    echo "$COUNT"
}

detect_conflicting_modules() {
    CONFLICTS=""
    CONFLICTS_JSON=""
    CONFLICT_COUNT=0
    MOD_ROOT="${COREFLOW_MODULES_ROOT:-/data/adb/modules}"
    [ -d "$MOD_ROOT" ] || return 0

    for DIR in "$MOD_ROOT"/*; do
        [ -d "$DIR" ] || continue
        [ ! -e "$DIR/disable" ] && [ ! -e "$DIR/remove" ] || continue
        MID="$(basename "$DIR")"
        case "$MID" in
            cfae_framework|coreflow_engine) continue ;;
        esac
        MPROP="$DIR/module.prop"
        [ -r "$MPROP" ] || continue
        MNAME="$(prop_value "$MPROP" name)"
        MDESC="$(prop_value "$MPROP" description)"
        FOLDED_ID_NAME="$(printf '%s %s' "$MID" "$MNAME" | tr 'A-Z' 'a-z')"
        FOLDED_ALL="$(printf '%s %s %s' "$MID" "$MNAME" "$MDESC" | tr 'A-Z' 'a-z')"
        IS_CONFLICT=0

        # 1. Known competing performance / thermal / scheduler / RAM-booster modules
        case "$FOLDED_ID_NAME" in
            *encore*|*uperf*|*perfmtk*|*fas-rs*|*fas_rs*|*fasrs*|*ktweak*|*magnetar*|*godspeed*|*celestial*|*strp*|*fkm*|*magisk-perf*|*kakarot*|*vortex*|*feast*|*nfs-injector*|*fde.ai*|*fde_ai*|*asopt*|*yc_sched*|*lyb*|*no-thermal*|*nothermal*|*stop-thermal*|*thermal-mod*|*thermal_mod*|*thermal-kill*|*disable-thermal*|*cpu-governor*|*uclamp*|*fpsgo*)
                IS_CONFLICT=1
                ;;
        esac

        # 2. Explicit kernel/thermal/CPU-tuner phrases in full metadata (zero false positives
        #    on harmless audio "bass boost", UI theme, or Play Integrity modules)
        if [ "$IS_CONFLICT" -eq 0 ]; then
            case "$FOLDED_ALL" in
                *"encore tweaks"*|*"fas-rs"*|*"fas_rs"*|*"franco kernel"*|*"uclamp"*|*"cpu governor"*|*"sched_boost"*|*"disable thermal"*|*"thermal throttling"*|*"thermal mod"*|*"thermal engine"*|*"kernel tweak"*|*"performance module"*|*"game optimizer"*|*"fpsgo"*|*"walt governor"*)
                    IS_CONFLICT=1
                    ;;
            esac
        fi

        if [ "$IS_CONFLICT" -eq 1 ]; then
            CONFLICT_COUNT=$((CONFLICT_COUNT + 1))
            if [ -n "$MNAME" ] && [ "$MNAME" != "$MID" ]; then
                ENTRY_LABEL="$MNAME ($MID)"
            else
                ENTRY_LABEL="$MID"
            fi
            SAFE_JSON_NAME="$(printf '%s' "$ENTRY_LABEL" | sed 's/["\\]/ /g')"
            if [ -z "$CONFLICTS" ]; then
                CONFLICTS="$ENTRY_LABEL"
                CONFLICTS_JSON="\"$SAFE_JSON_NAME\""
            else
                CONFLICTS="$CONFLICTS, $ENTRY_LABEL"
                CONFLICTS_JSON="$CONFLICTS_JSON,\"$SAFE_JSON_NAME\""
            fi
        fi
    done
}

# ---------------------------------------------------------------------------
# Staging Guards & Dynamic Metadata (Zero Hardcoded Version Strings)
# ---------------------------------------------------------------------------
[ -n "$MODPATH" ] || die "MODPATH is not provided by the root-manager installer."
[ -d "$MODPATH" ] || die "Module staging directory does not exist: $MODPATH"
[ ! -L "$MODPATH" ] || die "Module staging directory must not be a symlink."

STATE_DIR="${COREFLOW_STATE_DIR:-/data/adb/coreflow}"
LIVE_MOD="${COREFLOW_LIVE_MOD_DIR:-/data/adb/modules/cfae_framework}"

[ ! -L "$STATE_DIR" ] || die "Refusing symlinked runtime state directory: $STATE_DIR"
[ ! -L "$LIVE_MOD" ] || die "Refusing symlinked active module directory: $LIVE_MOD"
mkdir -p "$STATE_DIR" || die "Cannot prepare runtime state directory."
chmod 0700 "$STATE_DIR" 2>/dev/null || true

MODULE_ID="$(prop_value "$MODPATH/module.prop" id)"
MODULE_NAME="$(prop_value "$MODPATH/module.prop" name)"
MODULE_VERSION="$(prop_value "$MODPATH/module.prop" version)"
MODULE_CODE="$(prop_value "$MODPATH/module.prop" versionCode)"
[ -n "$MODULE_NAME" ] || MODULE_NAME="CoreFlow Engine"
[ -n "$MODULE_VERSION" ] || MODULE_VERSION="unknown"
[ -n "$MODULE_CODE" ] || MODULE_CODE="0"

PREV_VERSION=""
if [ -r "$LIVE_MOD/module.prop" ] && [ ! -L "$LIVE_MOD/module.prop" ]; then
    PREV_VERSION="$(prop_value "$LIVE_MOD/module.prop" version)"
fi

PREFLIGHT_REPORT="$MODULE_NAME $MODULE_VERSION (code $MODULE_CODE) — read-only installer preflight"

ui ""
ui "========================================================"
ui "  $MODULE_NAME $MODULE_VERSION"
ui "  Autonomous 9-Brain Android Stability & Efficiency"
ui "========================================================"

# ---------------------------------------------------------------------------
# 01 / PLATFORM & PACKAGE INTEGRITY
# ---------------------------------------------------------------------------
step "01 / PLATFORM & INTEGRITY"

INSTALL_ARCH="${ARCH:-}"
[ -n "$INSTALL_ARCH" ] || INSTALL_ARCH="$(uname -m 2>/dev/null)"
case "$INSTALL_ARCH" in
    arm64|aarch64|arm64-v8a) ;;
    *) die "Unsupported architecture ($INSTALL_ARCH). $MODULE_NAME requires ARM64." ;;
esac

API_LEVEL="${API:-}"
is_numeric "$API_LEVEL" || API_LEVEL="$(get_prop ro.build.version.sdk)"
is_numeric "$API_LEVEL" || die "Android API level could not be determined."
[ "$API_LEVEL" -ge 33 ] || die "Unsupported Android API $API_LEVEL. Android 13 (API 33+) is required."

ABI_LIST="$(get_prop ro.product.cpu.abilist64)"
case "$ABI_LIST" in
    *arm64-v8a*|'') ;;
    *) die "64-bit ABI list does not contain arm64-v8a: $ABI_LIST" ;;
esac

ANDROID_RELEASE="$(get_prop ro.build.version.release)"
BRAND="$(get_prop ro.product.brand)"
MODEL="$(get_prop ro.product.model)"
DEVICE="$(get_prop ro.product.device)"
KERNEL_RELEASE="$(uname -r 2>/dev/null || echo unknown)"
SELINUX_STATE="$(getenforce 2>/dev/null || echo unknown)"
ROOT_MANAGER=""
detect_root_manager

log_item "PASS" "Android ${ANDROID_RELEASE:-unknown} (API $API_LEVEL) · $INSTALL_ARCH · ${BRAND:-unknown} ${MODEL:-unknown} (${DEVICE:-unknown})"
log_item "INFO" "Kernel: ${KERNEL_RELEASE:-unknown} · $ROOT_MANAGER · SELinux ${SELINUX_STATE:-unknown}"
if [ -n "$PREV_VERSION" ]; then
    log_item "UPGRADE" "$PREV_VERSION -> $MODULE_VERSION (code $MODULE_CODE)"
else
    log_item "INSTALL" "Fresh installation: $MODULE_VERSION (code $MODULE_CODE)"
fi

if [ -n "$MODULE_ID" ]; then
    [ "$MODULE_ID" = "cfae_framework" ] || die "Unexpected module id: $MODULE_ID"
fi

CORE_BIN="$MODPATH/system/bin/coreflowd"
if [ ! -f "$CORE_BIN" ]; then
    if [ -f "$MODPATH/coreflowd" ] && [ ! -L "$MODPATH/coreflowd" ]; then
        mkdir -p "$MODPATH/system/bin" || die "Cannot create system/bin."
        cp -f "$MODPATH/coreflowd" "$CORE_BIN" || die "Cannot stage coreflowd."
    else
        die "coreflowd binary missing from package."
    fi
fi
[ ! -L "$CORE_BIN" ] || die "coreflowd must not be a symlink."
[ -s "$CORE_BIN" ] || die "coreflowd binary is empty."

if [ "${COREFLOW_TEST_ALLOW_NON_ELF_BINARY:-0}" = "1" ]; then
    log_item "TEST" "Non-ELF mock binary accepted by test harness"
else
    command -v od >/dev/null 2>&1 || die "od is required to verify the ELF binary."
    ELF_MAGIC="$(od -An -tx1 -N4 "$CORE_BIN" 2>/dev/null | tr -d ' \n')"
    ELF_CLASS="$(od -An -tx1 -j4 -N1 "$CORE_BIN" 2>/dev/null | tr -d ' \n')"
    ELF_ENDIAN="$(od -An -tx1 -j5 -N1 "$CORE_BIN" 2>/dev/null | tr -d ' \n')"
    ELF_MACHINE="$(od -An -tx1 -j18 -N2 "$CORE_BIN" 2>/dev/null | tr -d ' \n')"
    [ "$ELF_MAGIC" = "7f454c46" ] || die "coreflowd is not an ELF executable."
    [ "$ELF_CLASS" = "02" ] || die "coreflowd is not a 64-bit ELF binary."
    [ "$ELF_ENDIAN" = "01" ] || die "coreflowd is not little-endian ARM64 ELF."
    [ "$ELF_MACHINE" = "b700" ] || die "coreflowd ELF machine is not AArch64."
    log_item "PASS" "ELF64 AArch64 binary verified (sha256:$(sha256_short "$CORE_BIN")...)"
fi

for REQ_SCRIPT in service.sh post-fs-data.sh uninstall.sh action.sh; do
    [ -f "$MODPATH/$REQ_SCRIPT" ] || die "$REQ_SCRIPT missing from package."
done
if [ -f "$MODPATH/sepolicy.rule" ]; then
    log_item "PASS" "SELinux policy packaged ($(grep -c '^allow ' "$MODPATH/sepolicy.rule" 2>/dev/null || echo 0) scoped rules)"
fi
if [ -f "$MODPATH/webroot/index.html" ]; then
    log_item "PASS" "Bundled WebUI payload verified"
fi

# ---------------------------------------------------------------------------
# 02 / SOVEREIGN CONFLICT GATE
# ---------------------------------------------------------------------------
step "02 / SOVEREIGN CONFLICT GATE"

CONFLICTS=""
CONFLICTS_JSON=""
CONFLICT_COUNT=0
detect_conflicting_modules
CONFLICT_FILE="$STATE_DIR/detected_conflicts.json"

if [ "$CONFLICT_COUNT" -gt 0 ]; then
    if [ ! -L "$CONFLICT_FILE" ]; then
        if printf '{"count":%s,"modules":[%s]}\n' "$CONFLICT_COUNT" "$CONFLICTS_JSON" > "$CONFLICT_FILE.tmp.$$" 2>/dev/null &&
           chmod 0600 "$CONFLICT_FILE.tmp.$$" 2>/dev/null &&
           mv -f "$CONFLICT_FILE.tmp.$$" "$CONFLICT_FILE" 2>/dev/null; then
            :
        else
            rm -f "$CONFLICT_FILE.tmp.$$"
        fi
    fi
    log_item "BLOCK" "Active conflicting module(s): $CONFLICTS"
    ui "  Disable or remove competing performance/thermal modules"
    ui "  in your root manager, reboot, then flash $MODULE_NAME again."
    die "Aborted by Sovereign Guard due to conflicting module(s): $CONFLICTS"
else
    rm -f "$CONFLICT_FILE" 2>/dev/null || true
    log_item "PASS" "Zero conflicting performance/thermal modules active"
fi

# ---------------------------------------------------------------------------
# 03 / READ-ONLY HARDWARE PREFLIGHT
# ---------------------------------------------------------------------------
step "03 / HARDWARE PREFLIGHT (READ-ONLY)"

set_file_perm "$CORE_BIN" 0755 || die "Cannot set coreflowd executable permissions."

CAPABILITY_TMP="$STATE_DIR/install-capabilities.tmp.$$"
CAP_JSON=""
if "$CORE_BIN" --capabilities > "$CAPABILITY_TMP" 2>&1; then
    CAP_JSON="$(tail -n 1 "$CAPABILITY_TMP" 2>/dev/null || true)"
    chmod 0600 "$CAPABILITY_TMP" 2>/dev/null || true
    if [ -s "$CAPABILITY_TMP" ] && [ ! -L "$STATE_DIR/install-capabilities.log" ]; then
        mv -f "$CAPABILITY_TMP" "$STATE_DIR/install-capabilities.log"
    else
        rm -f "$CAPABILITY_TMP"
    fi
else
    rm -f "$CAPABILITY_TMP"
fi

THERMAL_COUNT="$(count_thermal_zones)"
PSI_COUNT=0
for PSI_DOMAIN in cpu memory io; do
    if [ -r "/proc/pressure/$PSI_DOMAIN" ]; then
        PSI_COUNT=$((PSI_COUNT + 1))
    fi
done

UMBRELLA_DETECTED="false"
UMBRELLA_SCHEMA=""

if [ -n "$CAP_JSON" ]; then
    SOC_MODEL="$(json_str "$CAP_JSON" "socModel")"
    GPU_MODEL="$(json_str "$CAP_JSON" "gpuModel")"
    STORAGE_TYPE="$(json_str "$CAP_JSON" "storageType")"
    RAM_GB="$(bytes_to_gb "$(json_val "$CAP_JSON" "ramBytes")")"
    ZRAM_GB="$(bytes_to_gb "$(json_val "$CAP_JSON" "zramBytes")")"
    CPU_CLUSTERS="$(json_val "$CAP_JSON" "cpuClusters")"
    REFRESH_HZ="$(json_val "$CAP_JSON" "refreshHz")"
    P_UCLAMP="$(json_val "$CAP_JSON" "perThreadUclampSupported")"
    P_MGLRU="$(json_val "$CAP_JSON" "mglruAvailable")"
    P_CG2="$(json_val "$CAP_JSON" "cgroupV2Available")"
    if [ "$(json_val "$CAP_JSON" "umbrellaKernelDetected")" = "true" ]; then
        UMBRELLA_DETECTED="true"
    fi
    UMB_SCH="$(json_val "$CAP_JSON" "schemaVersion")"
    if [ -n "$UMB_SCH" ] && [ "$UMB_SCH" != "0" ]; then
        UMBRELLA_SCHEMA="$UMB_SCH"
    fi

    log_item "HW" "SoC: ${SOC_MODEL:-auto} | GPU: ${GPU_MODEL:-auto} | Clusters: ${CPU_CLUSTERS:-?}"
    log_item "HW" "Storage: ${STORAGE_TYPE:-auto} | RAM: ${RAM_GB} GB | ZRAM: ${ZRAM_GB} GB | Panel: ${REFRESH_HZ:-?} Hz"
    log_item "CAP" "UClamp=${P_UCLAMP:-defer} · MGLRU=${P_MGLRU:-defer} · cgroup2=${P_CG2:-defer} · Zones=$THERMAL_COUNT · PSI=$PSI_COUNT/3"
else
    log_item "DEFER" "Full hardware discovery will run at daemon startup ($THERMAL_COUNT zones, PSI $PSI_COUNT/3)"
fi

if [ "$UMBRELLA_DETECTED" != "true" ]; then
    if [ -r "/sys/kernel/umbrella/version" ] && [ ! -L "/sys/kernel/umbrella/version" ]; then
        UMB_VER_FILE="$(head -n 1 /sys/kernel/umbrella/version 2>/dev/null | tr -dc '0-9' || true)"
        if [ -n "$UMB_VER_FILE" ] && [ "$UMB_VER_FILE" != "0" ]; then
            UMBRELLA_DETECTED="true"
            UMBRELLA_SCHEMA="$UMB_VER_FILE"
        fi
    else
        case "$KERNEL_RELEASE" in
            *[Uu]mbrella-[Mm]ystivara*|*-[Uu]mbrella*) UMBRELLA_DETECTED="true" ;;
        esac
    fi
fi
if [ "$UMBRELLA_DETECTED" = "true" ]; then
    log_item "KERNEL" "Umbrella Kernel detected${UMBRELLA_SCHEMA:+ (contract v$UMBRELLA_SCHEMA)}"
fi

# ---------------------------------------------------------------------------
# 04 / CONFIGURATION, OBSERVATION & PERMISSIONS
# ---------------------------------------------------------------------------
step "04 / CONFIGURATION & STAGING"

USER_CONF="$STATE_DIR/coreflow.conf"
DEFAULT_CONF="$MODPATH/system/etc/coreflow/default.conf"
if [ -f "$USER_CONF" ] && [ ! -L "$USER_CONF" ]; then
    if [ ! -L "$STATE_DIR/coreflow.conf.bak" ]; then
        if cp -f "$USER_CONF" "$STATE_DIR/coreflow.conf.bak" 2>/dev/null; then
            chmod 0600 "$STATE_DIR/coreflow.conf.bak" 2>/dev/null || true
        fi
    fi
    log_item "KEEP" "Preserved user configuration & exclusions ($USER_CONF)"
elif [ -f "$DEFAULT_CONF" ] && [ ! -L "$DEFAULT_CONF" ]; then
    TMP_CONF="$USER_CONF.tmp.$$"
    rm -f "$TMP_CONF"
    if cp -f "$DEFAULT_CONF" "$TMP_CONF" && chmod 0600 "$TMP_CONF" && mv -f "$TMP_CONF" "$USER_CONF"; then
        log_item "INIT" "Initialized default configuration ($USER_CONF)"
    else
        rm -f "$TMP_CONF"
        log_item "WARN" "Could not write default config; daemon will use compiled defaults"
    fi
fi

if [ -z "$PREV_VERSION" ] || [ "$PREV_VERSION" != "$MODULE_VERSION" ]; then
    log_item "LEARN" "Active tuning starts right after boot; 24–48h calibration overlay will self-correct continuously"
fi

# Persist read-only preflight log
PREFLIGHT_LOG="$STATE_DIR/install-preflight.log"
if [ ! -L "$PREFLIGHT_LOG" ]; then
    PREFLIGHT_TMP="$PREFLIGHT_LOG.tmp.$$"
    rm -f "$PREFLIGHT_TMP"
    if printf '%s\n' "$PREFLIGHT_REPORT" > "$PREFLIGHT_TMP" &&
       chmod 0600 "$PREFLIGHT_TMP" &&
       mv -f "$PREFLIGHT_TMP" "$PREFLIGHT_LOG"; then
        :
    else
        rm -f "$PREFLIGHT_TMP"
    fi
fi

# Clean legacy module ID migration if present
if [ -d /data/adb/modules/coreflow_engine ] &&
   [ "$MODPATH" != /data/adb/modules/coreflow_engine ]; then
    log_item "MIGRATE" "Marked legacy module coreflow_engine for root-manager removal"
    touch /data/adb/modules/coreflow_engine/remove 2>/dev/null || true
fi

set_file_perm "$MODPATH/service.sh" 0755
set_file_perm "$MODPATH/post-fs-data.sh" 0755
set_file_perm "$MODPATH/uninstall.sh" 0755
set_file_perm "$MODPATH/action.sh" 0755
set_file_perm "$MODPATH/customize.sh" 0755
set_file_perm "$MODPATH/module.prop" 0644
set_file_perm "$MODPATH/sepolicy.rule" 0644
set_file_perm "$MODPATH/system/etc/coreflow/default.conf" 0644
set_webroot_perm "$MODPATH/webroot"

# ---------------------------------------------------------------------------
# 05 / ATOMIC HOT-UPGRADE OR FRESH STAGING
# ---------------------------------------------------------------------------
step "05 / ACTIVATION"

if [ -d "$LIVE_MOD" ] && [ "$MODPATH" != "$LIVE_MOD" ]; then
    log_item "STAGE" "Performing atomic live hot-upgrade..."
    UPGRADE_OK=1

    stage_and_replace "$CORE_BIN" "$LIVE_MOD/system/bin/coreflowd" 0755 || UPGRADE_OK=0
    stage_optional "$MODPATH/system/etc/coreflow/default.conf" "$LIVE_MOD/system/etc/coreflow/default.conf" 0644 || UPGRADE_OK=0
    stage_optional "$MODPATH/module.prop" "$LIVE_MOD/module.prop" 0644 || UPGRADE_OK=0
    stage_optional "$MODPATH/service.sh" "$LIVE_MOD/service.sh" 0755 || UPGRADE_OK=0
    stage_optional "$MODPATH/post-fs-data.sh" "$LIVE_MOD/post-fs-data.sh" 0755 || UPGRADE_OK=0
    stage_optional "$MODPATH/uninstall.sh" "$LIVE_MOD/uninstall.sh" 0755 || UPGRADE_OK=0
    stage_optional "$MODPATH/action.sh" "$LIVE_MOD/action.sh" 0755 || UPGRADE_OK=0
    stage_optional "$MODPATH/customize.sh" "$LIVE_MOD/customize.sh" 0755 || UPGRADE_OK=0
    stage_optional "$MODPATH/sepolicy.rule" "$LIVE_MOD/sepolicy.rule" 0644 || UPGRADE_OK=0

    if [ -d "$MODPATH/webroot" ]; then
        mkdir -p "$LIVE_MOD/webroot" || UPGRADE_OK=0
        cp -rf "$MODPATH/webroot/." "$LIVE_MOD/webroot/" 2>/dev/null || UPGRADE_OK=0
        set_webroot_perm "$LIVE_MOD/webroot" || UPGRADE_OK=0
    fi

    if [ "$UPGRADE_OK" -ne 1 ]; then
        log_item "WARN" "Live staging incomplete; reboot once to activate $MODULE_VERSION"
    else
        LIVE_BIN="$LIVE_MOD/system/bin/coreflowd"
        "$LIVE_BIN" --stop >/dev/null 2>&1 || killall -TERM coreflowd >/dev/null 2>&1 || true

        # Safety markers are authoritative; hot-upgrade never clears SAFE_MODE/DISABLE.
        if [ -e "$STATE_DIR/SAFE_MODE" ] || [ -e "$STATE_DIR/DISABLE" ] ||
           [ -e "$LIVE_MOD/disable" ] || [ -e /data/adb/modules/coreflow_engine/disable ]; then
            log_item "SAFE" "SAFE_MODE/DISABLE marker preserved; automatic restart skipped"
        else
            mkdir -p "$STATE_DIR/logs" 2>/dev/null || true
            LIVE_LOG="$STATE_DIR/logs/coreflowd.log"
            LIVE_SERVICE="$LIVE_MOD/service.sh"
            if [ -f "$LIVE_SERVICE" ] && [ ! -L "$LIVE_SERVICE" ] && [ ! -L "$LIVE_LOG" ]; then
                chmod 0755 "$LIVE_SERVICE" 2>/dev/null || true
                COREFLOW_STATE_DIR="$STATE_DIR" COREFLOW_SKIP_BOOT_WAIT=1 \
                    sh "$LIVE_SERVICE" >/dev/null 2>&1 || true
                START_ATTEMPT=0
                DAEMON_READY=0
                while [ "$START_ATTEMPT" -lt 20 ]; do
                    if "$LIVE_BIN" --status 2>/dev/null | grep -q '"running":true'; then
                        DAEMON_READY=1
                        break
                    fi
                    sleep 0.5
                    START_ATTEMPT=$((START_ATTEMPT + 1))
                done
                if [ "$DAEMON_READY" -eq 1 ]; then
                    log_item "LIVE" "$MODULE_NAME $MODULE_VERSION restarted & verified via --status"
                else
                    log_item "WARN" "Live restart unconfirmed; reboot once to activate $MODULE_VERSION"
                fi
            else
                log_item "WARN" "Live service.sh unavailable; reboot once to activate $MODULE_VERSION"
            fi
        fi
    fi
else
    log_item "DONE" "Staging complete — reboot once to mount module & start coreflowd"
fi

ui ""
ui "========================================================"
ui "  $MODULE_NAME $MODULE_VERSION — Ready"
ui "  App/WebUI : CoreFlow Companion or KernelSU/APatch WebUI"
ui "  Safety    : Zero install mutations · CFJ4 OEM rollback"
ui "  Preflight : $STATE_DIR/install-preflight.log"
ui "========================================================"
ui ""
