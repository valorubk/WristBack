package dev.round.wristback;

/** Fixed, one-shot change for WristBack's service only. Never accept command text from IPC. */
final class ServiceActivation {
    private ServiceActivation() {}
    static final String PACKAGE = "dev.round.wristback";
    static final String SERVICE = PACKAGE + "/.WristService";
    // Reject malformed previous settings, re-check immediately before writing, never clear a list.
    static final String SCRIPT = """
            svc='@SERVICE@'
            read_list() { settings --user current get secure enabled_accessibility_services; }
            old=$(read_list) || exit 1
            case ":$old:" in
              *":$svc:"*|*":dev.round.wristback/dev.round.wristback.WristService:"*) echo LISTED; exit 0 ;;
            esac
            case "$old" in
              null|'') next="$svc" ;;
              *) [ "${#old}" -le 16000 ] && [ "$(printf '%s' "$old" | wc -l)" -eq 0 ] || exit 2
                 printf '%s' "$old" | grep -Eq '^[a-zA-Z0-9_.]+/[a-zA-Z0-9_.$]+(:[a-zA-Z0-9_.]+/[a-zA-Z0-9_.$]+)*$' || exit 2
                 next="$old:$svc" ;;
            esac
            verify=$(read_list) || exit 3
            [ "$verify" = "$old" ] || exit 4
            settings --user current put secure enabled_accessibility_services "$next" || exit 5
            [ "$(read_list)" = "$next" ] && echo LISTED
            """.replace("@SERVICE@", SERVICE);
}
