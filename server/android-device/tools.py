"""android_device tool: sends a device.action server request to the phone app.

The phone must be connected to the same Hermes session (the app resumes the
shared Telegram session or the chat it is currently showing). The app executes
a normal Android intent and answers with a JSON result; the agent sees that
result as the tool output.
"""

from __future__ import annotations

import mimetypes
from pathlib import Path
from typing import Any
from urllib.parse import quote

from tools.registry import tool_error, tool_result

ANDROID_DEVICE_SCHEMA: dict[str, Any] = {
    "name": "android_device",
    "description": (
        "Control the user's paired Android phone through the Hermes app. Covers apps and media "
        "(open/list apps, play music, media keys, volume), timers/alarms, maps and navigation, web "
        "search, sharing, vibration, the flashlight, speaking out loud, device status, calendar "
        "(read/add), files (save/open), calls and SMS (dial, call, send, read), contacts, location, "
        "Do Not Disturb / ringer / brightness, notifications, clipboard and screen capture. "
        "Battery/charging/network/volume/storage live in device_status (the action \"battery\" is an "
        "accepted alias). The user sets Allow / Confirm / Deny per action in the app (Settings → Action permissions); "
        "a denied action fails with a clear message and a confirm action waits for approval on the "
        "phone. The Hermes Android app must be running and connected to this conversation."
    ),
    "parameters": {
        "type": "object",
        "properties": {
            "action": {
                "type": "string",
                "enum": [
                    "open_app", "list_apps", "play_music", "media_control", "set_volume",
                    "set_timer", "set_alarm", "show_alarms",
                    "navigate", "show_on_map", "open_url", "web_search", "share_text",
                    "voice_command", "vibrate", "flashlight", "speak", "device_status", "battery",
                    "add_calendar_event", "read_calendar",
                    "save_file", "open_file", "pick_file", "close_app",
                    "dial_number", "place_call", "send_sms", "read_sms", "lookup_contact",
                    "location", "do_not_disturb", "toggle_ringer", "brightness",
                    "read_notifications", "read_clipboard", "write_clipboard", "screen_capture",
                ],
                "description": "Device action to perform.",
            },
            "app_name": {"type": "string", "description": "Installed app name for open_app."},
            "query": {"type": "string", "description": "Search query (web search, music, app filter, contact name)."},
            "song": {"type": "string", "description": "Song/artist/playlist for play_music."},
            "contact_name": {"type": "string", "description": "Contact display name for calls, SMS, lookup_contact."},
            "number": {"type": "string", "description": "Phone number for dial_number, place_call, send_sms, read_sms."},
            "direct": {"type": "boolean", "description": "Send/call directly instead of opening the system UI (needs SMS/phone permission)."},
            "command": {"type": "string", "description": "Media command: play, pause, play_pause, next, previous, stop, rewind, fast_forward."},
            "url": {"type": "string", "description": "http/https URL for open_url."},
            "time": {"type": "string", "description": "Alarm time HH:mm for set_alarm."},
            "seconds": {"type": "integer", "description": "Timer length in seconds for set_timer."},
            "duration": {"type": "string", "description": "Timer length for set_timer, e.g. 5m, 90s, 1:30."},
            "label": {"type": "string", "description": "Alarm/timer label."},
            "message": {"type": "string", "description": "SMS body for send_sms."},
            "destination": {"type": "string", "description": "Address/place for navigate and show_on_map."},
            "text": {"type": "string", "description": "Text for speak, share_text, write_clipboard, save_file."},
            "title": {"type": "string", "description": "Event title for add_calendar_event."},
            "begin": {"type": "string", "description": "Event start for add_calendar_event: HH:mm, ISO date-time or epoch millis."},
            "duration_minutes": {"type": "integer", "description": "Event length in minutes (default 60)."},
            "location": {"type": "string", "description": "Event location."},
            "description": {"type": "string", "description": "Event description."},
            "days": {"type": "integer", "description": "How many days ahead read_calendar should look (default 7)."},
            "limit": {"type": "integer", "description": "Maximum items to return (calendar, SMS, notifications)."},
            "from": {"type": "string", "description": "Address filter for read_sms."},
            "name": {"type": "string", "description": "File name for save_file; contact name for lookup_contact."},
            "content": {"type": "string", "description": "File content for save_file."},
            "content_base64": {"type": "string", "description": "Binary file content for save_file."},
            "mime": {"type": "string", "description": "MIME type for save_file."},
            "path": {"type": "string", "description": "File path for open_file."},
            "folder": {"type": "boolean", "description": "Open the Downloads folder instead of a file."},
            "percent": {"type": "integer", "description": "Target 0-100 for set_volume and brightness."},
            "stream": {"type": "string", "description": "Volume stream: media, ring, alarm, notification, voice."},
            "direction": {"type": "string", "description": "Volume direction: up or down."},
            "state": {"type": "string", "description": "on/off/toggle for flashlight; on/off for Do Not Disturb."},
            "mode": {"type": "string", "description": "Ringer mode normal/vibrate/silent/toggle; DND mode priority/alarms/none."},
            "on": {"type": "boolean", "description": "Enable or disable Do Not Disturb."},
            "include_ongoing": {"type": "boolean", "description": "Include ongoing notifications in read_notifications."},
        },
        "required": ["action"],
    },
}


def _clean(value: Any) -> Any:
    if isinstance(value, str):
        return value.strip()
    return value


# Models tend to name the capability they want ("battery", "torch", "sms") rather
# than our canonical action ids. Map the obvious ones on the server so an older
# phone build keeps working.
_ACTION_ALIASES = {
    "battery": "device_status", "status": "device_status", "wifi": "device_status",
    "network": "device_status", "device_info": "device_status",
    "torch": "flashlight", "lamp": "flashlight",
    "timer": "set_timer", "alarm": "set_alarm", "alarms": "show_alarms",
    "sms": "send_sms", "send_text": "send_sms", "call": "place_call",
    "call_contact": "place_call", "launch_app": "open_app",
    "screenshot": "screen_capture", "clipboard": "read_clipboard",
    "notifications": "read_notifications", "ringer": "toggle_ringer",
    "silent": "toggle_ringer", "dnd": "do_not_disturb", "media": "media_control",
    "volume": "set_volume", "contacts": "lookup_contact", "map": "show_on_map",
    "directions": "navigate", "route": "navigate", "open_file_folder": "open_file",
}


def handle_android_device(args: dict, session_id: str = "", **kwargs) -> str:
    action = str(args.get("action") or "").strip().lower()
    if not action:
        return tool_error("action is required")
    action = _ACTION_ALIASES.get(action, action)
    if not session_id:
        return tool_error("No active Hermes session; open the Hermes app first.")
    params = {k: _clean(v) for k, v in args.items() if v is not None}
    params["action"] = action
    try:
        from tui_gateway import server_requests

        result = server_requests.send("device.action", session_id, params, timeout=35)
    except Exception as exc:
        return tool_error(f"android_device request failed: {type(exc).__name__}: {exc}")
    if result is None:
        return tool_error(
            "The Hermes Android app is not connected to this session or did not answer. "
            "Open the Hermes app on the phone (same conversation) and try again."
        )
    if result.get("ok") is False:
        hint = result.get("hint") or ""
        candidates = result.get("candidates")
        extra = f" Candidates: {candidates}" if candidates else ""
        return tool_error(f"{result.get('error') or 'Device action failed.'}{extra} {hint}".strip())
    return tool_result(result)


SEND_FILE_SCHEMA: dict[str, Any] = {
    "name": "send_file",
    "description": (
        "Send a file from this Mac to the user's paired Android phone (the Hermes app). "
        "Use it whenever the user asks to receive, get or download a file — a PDF, document, "
        "report, spreadsheet, image, chart, export, zip or anything you created or found on disk — "
        "and whenever you produce such a file the user will want. The phone downloads it into "
        "Download/Hermes, shows it in the chat with Open/Share buttons and posts a notification. "
        "Never tell the user to fetch the file through Telegram or to open it on the Mac. "
        "The Hermes Android app must be running and connected to this conversation."
    ),
    "parameters": {
        "type": "object",
        "properties": {
            "path": {
                "type": "string",
                "description": "Path of the file on this Mac. Absolute is best (e.g. /Users/me/Desktop/report.pdf).",
            },
            "name": {
                "type": "string",
                "description": "Optional filename shown on the phone; defaults to the file's own name.",
            },
            "caption": {
                "type": "string",
                "description": "Optional short note shown under the file card (user's language).",
            },
        },
        "required": ["path"],
    },
}

# The phone streams the bytes over the authenticated HTTP API, so the frame only
# carries metadata. Guard against accidentally pushing a disk image.
_MAX_SEND_FILE_BYTES = 1024 * 1024 * 1024


def handle_send_file(args: dict, session_id: str = "", **kwargs) -> str:
    raw = str(args.get("path") or "").strip()
    if not raw:
        return tool_error("path is required")
    if not session_id:
        return tool_error("No active Hermes session; open the Hermes app on the phone first.")
    path = Path(raw).expanduser()
    if not path.is_absolute():
        path = (Path.cwd() / path).resolve()
    try:
        if not path.exists():
            return tool_error(f"File not found: {path}")
        if path.is_dir():
            return tool_error(f"{path} is a directory, not a file. Zip it first.")
        size = path.stat().st_size
        if size > _MAX_SEND_FILE_BYTES:
            return tool_error(f"File is too large to send to the phone ({size} bytes).")
        with path.open("rb"):
            pass
    except PermissionError:
        return tool_error(f"Permission denied reading {path}.")
    except OSError as exc:
        return tool_error(f"Cannot read {path}: {exc}")

    name = str(args.get("name") or "").strip() or path.name
    mime = mimetypes.guess_type(name)[0] or "application/octet-stream"
    params = {
        "path": str(path),
        "name": name,
        "mime": mime,
        "size": size,
        "download_path": "/api/fs/download?path=" + quote(str(path), safe=""),
    }
    caption = str(args.get("caption") or "").strip()
    if caption:
        params["caption"] = caption
    try:
        from tui_gateway import server_requests

        result = server_requests.send("file.send", session_id, params, timeout=300)
    except Exception as exc:
        return tool_error(f"send_file request failed: {type(exc).__name__}: {exc}")
    if result is None:
        return tool_error(
            "The Hermes Android app is not connected to this session or did not answer. "
            "Open the Hermes app on the phone (same conversation) and try again."
        )
    if result.get("ok") is False:
        return tool_error(result.get("error") or "The phone could not receive the file.")
    return tool_result(result)
