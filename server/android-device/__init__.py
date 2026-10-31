"""Hermes tool that drives the paired Hermes Android app over its JSON-RPC WebSocket."""

from __future__ import annotations

from pydantic import ConfigDict, Field

from tui_gateway.contracts.base import JsonValue, Result
from tui_gateway.contracts.registry import server_request
from tui_gateway.contracts.server_requests import ServerRequestParams

from . import tools as _t


class DeviceActionParams(ServerRequestParams):
    """One device action; ``session_id`` is added by the transport."""

    action: str
    app_name: str | None = None
    query: str | None = None
    song: str | None = None
    contact_name: str | None = None
    number: str | None = None
    direct: bool | None = None
    command: str | None = None
    url: str | None = None
    time: str | None = None
    seconds: int | None = None
    duration: str | None = None
    label: str | None = None
    message: str | None = None
    destination: str | None = None
    text: str | None = None
    title: str | None = None
    begin: str | None = None
    duration_minutes: int | None = None
    location: str | None = None
    description: str | None = None
    days: int | None = None
    limit: int | None = None
    from_: str | None = None
    name: str | None = None
    content: str | None = None
    content_base64: str | None = None
    mime: str | None = None
    path: str | None = None
    folder: bool | None = None
    percent: int | None = None
    stream: str | None = None
    direction: str | None = None
    state: str | None = None
    mode: str | None = None
    on: bool | None = None
    include_ongoing: bool | None = None

    model_config = ConfigDict(populate_by_name=True, extra="allow")
    from_: str | None = Field(default=None, alias="from")


class DeviceActionResult(Result):
    """The phone's answer; actions evolve faster than this schema, so allow extras."""

    model_config = ConfigDict(extra="allow")
    ok: bool = False
    error: str | None = None
    action: str | None = None
    app: str | None = None
    package: str | None = None
    apps: JsonValue = None
    candidates: JsonValue = None
    query: str | None = None
    mode: str | None = None
    message: str | None = None
    command: str | None = None
    contact: str | None = None
    number: str | None = None
    time: str | None = None
    label: str | None = None
    url: str | None = None
    need_permission: str | None = None
    hint: str | None = None


server_request(
    "device.action",
    params=DeviceActionParams,
    result=DeviceActionResult,
    doc="Ask the paired Hermes Android app to perform a device action.",
)


class FileSendParams(ServerRequestParams):
    """One outgoing file; ``session_id`` is added by the transport. The phone fetches
    the bytes itself from ``download_path`` over the authenticated HTTP API."""

    path: str
    name: str | None = None
    mime: str | None = None
    size: int | None = None
    caption: str | None = None
    download_path: str | None = None


class FileSendResult(Result):
    """The phone's answer once the file is stored (or why it failed)."""

    model_config = ConfigDict(extra="allow")
    ok: bool = False
    error: str | None = None
    name: str | None = None
    size: int | None = None
    saved_to: str | None = None
    mime: str | None = None


server_request(
    "file.send",
    params=FileSendParams,
    result=FileSendResult,
    doc="Ask the paired Hermes Android app to download a file into its Downloads folder.",
)


def register(ctx) -> None:
    ctx.register_tool(
        name="android_device",
        toolset="android_device",
        schema=_t.ANDROID_DEVICE_SCHEMA,
        handler=_t.handle_android_device,
        emoji="📱",
    )
    ctx.register_tool(
        name="send_file",
        toolset="android_device",
        schema=_t.SEND_FILE_SCHEMA,
        handler=_t.handle_send_file,
        emoji="📎",
    )
