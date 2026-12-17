#!/bin/bash
set -euo pipefail

work=$(dirname "$CHAT_OTA_FILE")
mountpoint=
image_attached=false
replacement=
incoming=
old=
parent_exited=false

detach_image() {
    if $image_attached; then
        /usr/bin/hdiutil detach "$mountpoint" || return
        image_attached=false
    fi
    if [[ -n "$mountpoint" ]]; then
        /bin/rmdir "$mountpoint" || return
        mountpoint=
    fi
}

finish() {
    status=$?
    trap - EXIT
    set +e
    if [[ -n "$old" && -d "$old" && ! -e "$CHAT_OTA_DESTINATION" ]]; then
        /bin/mv "$old" "$CHAT_OTA_DESTINATION"
    fi
    detach_image
    if [[ -n "$CHAT_OTA_SERVER" ]]; then
        /bin/rm -f "$CHAT_OTA_SERVER/server.stop"
    fi
    if $parent_exited && [[ "$status" -ne 0 ]]; then
        /usr/bin/printf 'failed %s\n' "$CHAT_OTA_VERSION" > "$CHAT_OTA_STATE/result.txt"
    fi
    /bin/rm -f "$CHAT_OTA_STATE/installing"
    if $parent_exited; then
        if /usr/bin/open "$CHAT_OTA_DESTINATION"; then
            if [[ "$status" -eq 0 && -n "$old" ]]; then
                /bin/rm -rf "$old"
            fi
        else
            /usr/bin/printf 'failed %s\n' "$CHAT_OTA_VERSION" > "$CHAT_OTA_STATE/result.txt"
            if [[ -n "$old" && -d "$old" && -d "$CHAT_OTA_DESTINATION" ]] &&
                    /bin/mv "$CHAT_OTA_DESTINATION" "$incoming" &&
                    /bin/mv "$old" "$CHAT_OTA_DESTINATION"; then
                /usr/bin/open "$CHAT_OTA_DESTINATION"
            fi
        fi
    fi
    if [[ -n "$replacement" && ! -e "$old" ]]; then
        /bin/rm -rf "$replacement"
    fi
    /bin/rm -f "$CHAT_OTA_FILE" "$work/install.sh" "$work/helper.ready"
    /bin/rmdir "$work"
}

trap finish EXIT
/usr/bin/touch "$work/helper.ready"
for ((attempt = 0; attempt < 300; attempt++)); do
    if ! /bin/kill -0 "$CHAT_OTA_PARENT" 2>/dev/null; then
        parent_exited=true
        break
    fi
    /bin/sleep 0.1
done
$parent_exited

if [[ -n "$CHAT_OTA_SERVER" && -f "$CHAT_OTA_SERVER/server.ready" ]]; then
    /bin/cp "$CHAT_OTA_SERVER/server.ready" "$CHAT_OTA_SERVER/server.stop"
    for ((attempt = 0; attempt < 150; attempt++)); do
        [[ -f "$CHAT_OTA_SERVER/server.ready" ]] || break
        /bin/sleep 0.1
    done
    [[ ! -f "$CHAT_OTA_SERVER/server.ready" ]]
fi

actual=$(/usr/bin/shasum -a 256 "$CHAT_OTA_FILE")
[[ "${actual%% *}" == "$CHAT_OTA_SHA256" ]]
mountpoint="$work/update-media.noindex"
/bin/mkdir "$mountpoint"
/usr/bin/hdiutil attach -nobrowse -noautoopen -readonly -mountpoint "$mountpoint" "$CHAT_OTA_FILE"
image_attached=true
source="$mountpoint/Chat.app"
plist="$source/Contents/Info.plist"
[[ $(/usr/libexec/PlistBuddy -c 'Print :CFBundleIdentifier' "$plist") == io.github.jiangnanzhang.chat ]]
[[ $(/usr/libexec/PlistBuddy -c 'Print :CFBundleShortVersionString' "$plist") == "$CHAT_OTA_VERSION" ]]
replacement=$(/usr/bin/mktemp -d "$(dirname "$CHAT_OTA_DESTINATION")/.Chat-update.XXXXXX")
incoming="$replacement/incoming"
old="$replacement/previous"
/usr/bin/ditto "$source" "$incoming"
detach_image
/bin/mv "$CHAT_OTA_DESTINATION" "$old"
/bin/mv "$incoming" "$CHAT_OTA_DESTINATION"
