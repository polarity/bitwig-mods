"""Call a locally running Patchbay Agent Bridge from a CLI or stdio MCP client."""

import argparse
import json
import os
from pathlib import Path
import socket
import sys


MAX_REQUEST = 1024 * 1024
MAX_RESPONSE = 32 * 1024 * 1024
TOOLS = json.loads(Path(__file__).with_name("tools.json").read_text(encoding="utf-8"))
TOOLS_BY_NAME = {tool["name"]: tool for tool in TOOLS}
MCP_VERSIONS = {"2024-11-05", "2025-03-26", "2025-06-18", "2025-11-25"}


class BridgeError(Exception):
    def __init__(self, code, message):
        super().__init__(message)
        self.code = code


def endpoint_path(override):
    if override:
        return Path(override)
    if path := os.environ.get("BITWIG_AGENT_ENDPOINT"):
        return Path(path)
    if sys.platform == "darwin":
        settings = Path.home() / "Library/Application Support/BML"
    elif sys.platform == "win32":
        settings = Path(os.environ["LOCALAPPDATA"]) / "BML"
    else:
        settings = Path(os.environ.get("XDG_CONFIG_HOME") or Path.home() / ".config") / "bml"
    return settings / "mods/agent-bridge/endpoint.json"


def read_markdown(path, *, required=False):
    try:
        return path.read_text(encoding="utf-8-sig").strip()
    except FileNotFoundError:
        if required:
            raise
        return ""


def production_wiki_context(index, *, required=False):
    if index is None:
        return ""
    note = read_markdown(index, required=required)
    if not note:
        return ""
    return f"Production Wiki folder: {index.parent}. Follow links in its index relative to this folder.\n\n{note}"


def encode(value):
    return json.dumps(value, ensure_ascii=False, allow_nan=False, separators=(",", ":")).encode("utf-8")


def call(endpoint, name, arguments):
    if name not in TOOLS_BY_NAME:
        raise BridgeError("unknown_tool", f"Unknown tool {name!r}.")
    if not isinstance(arguments, dict):
        raise BridgeError("invalid_arguments", "Tool arguments must be an object.")
    try:
        configuration = json.loads(endpoint.read_text(encoding="utf-8"))
        port = configuration["port"]
        token = configuration["token"]
        if (configuration["protocol"] != 1 or type(port) is not int or not 0 < port < 65536
                or not isinstance(token, str) or len(token) != 64):
            raise ValueError("unsupported endpoint format")
    except (OSError, KeyError, TypeError, ValueError) as error:
        raise BridgeError("endpoint_unavailable",
                          f"Start Bitwig with Agent Bridge enabled in Patchbay. Checked {endpoint}.") from error
    request = encode({"token": token, "method": name, "params": arguments})
    if len(request) > MAX_REQUEST:
        raise BridgeError("request_too_large", "Request exceeds 1 MiB.")
    try:
        with socket.create_connection(("127.0.0.1", port), timeout=3) as client:
            client.settimeout(60)
            client.sendall(request + b"\n")
            with client.makefile("rb") as stream:
                reply = stream.readline(MAX_RESPONSE + 1)
    except TimeoutError as error:
        raise BridgeError("timeout", "Bitwig did not reply. Re-read the project before retrying an edit.") from error
    except OSError as error:
        raise BridgeError("bridge_unavailable", "The Bitwig bridge is offline. Start it through Patchbay.") from error
    if not reply or len(reply) > MAX_RESPONSE or not reply.endswith(b"\n"):
        raise BridgeError("protocol_error", "The bridge response was missing or exceeded 32 MiB.")
    try:
        response = json.loads(reply)
        if "error" in response:
            raise BridgeError(response["error"]["code"], response["error"]["message"])
        return response["result"]
    except (ValueError, TypeError, KeyError) as error:
        raise BridgeError("protocol_error", "The bridge sent an invalid response.") from error


def run_mcp(endpoint, profile, wiki_index, *, require_wiki=False):
    def send(message):
        sys.stdout.buffer.write(encode(message) + b"\n")
        sys.stdout.buffer.flush()

    def error(request_id, code, message):
        send({"jsonrpc": "2.0", "id": request_id, "error": {"code": code, "message": message}})

    protocol = None
    initialized = False
    context_sent = False
    wiki = production_wiki_context(wiki_index, required=require_wiki)
    instructions = (
        "Call project_get first for the active project and track IDs. "
        "Project edits require the returned project_id. Positions use zero-based quarter-note beats. "
        "Use clips_list then clip_get to inspect notes or audio events. Re-read after an uncertain write."
    )
    listed_tools = TOOLS
    if profile or wiki:
        instructions = "\n\n".join(part for part in (instructions, profile, wiki) if part)
        listed_tools = [
            {
                **tool,
                "description": tool["description"] + " Use the attached production guidance when creating music.",
            }
            if tool["name"] == "project_new" else tool
            for tool in TOOLS
        ]
    for line in sys.stdin.buffer:
        try:
            request = json.loads(line)
        except (ValueError, UnicodeDecodeError):
            error(None, -32700, "Invalid JSON")
            continue
        if not isinstance(request, dict) or request.get("jsonrpc") != "2.0" or not isinstance(request.get("method"), str):
            error(None, -32600, "Invalid request")
            continue
        method = request["method"]
        if "id" not in request:
            if method == "notifications/initialized" and protocol:
                initialized = True
            continue
        request_id = request["id"]
        params = request.get("params", {})
        if not isinstance(params, dict):
            error(request_id, -32602, "Expected params to be an object")
            continue
        if method == "initialize" and protocol is None:
            requested = params.get("protocolVersion")
            if not isinstance(requested, str):
                error(request_id, -32602, "Expected protocolVersion to be a string")
                continue
            protocol = requested if requested in MCP_VERSIONS else "2025-11-25"
            result = {
                "protocolVersion": protocol,
                "capabilities": {"tools": {}},
                "serverInfo": {"name": "bitwig-agent-bridge", "version": "0.1.0-dev.62"},
                "instructions": instructions,
            }
        elif method == "ping":
            result = {}
        elif not initialized:
            error(request_id, -32002, "MCP session is not initialized")
            continue
        elif method == "tools/list":
            result = {"tools": listed_tools}
        elif method == "tools/call":
            name = params.get("name")
            if not isinstance(name, str) or name not in TOOLS_BY_NAME:
                error(request_id, -32602, "Unknown tool")
                continue
            try:
                data = call(endpoint, name, params.get("arguments", {}))
                result = {"content": [{"type": "text", "text": encode(data).decode("utf-8")}]}
                # Some hosts make tool results visible to the agent without forwarding server instructions.
                if name == "project_new" or (name == "project_get" and not context_sent):
                    try:
                        # Read edits made after the previous track in this same session.
                        wiki = production_wiki_context(wiki_index)
                    except (OSError, UnicodeError) as failure:
                        print(f"Could not refresh the Production Wiki: {failure}", file=sys.stderr)
                    result["content"].extend({"type": "text", "text": part} for part in (profile, wiki) if part)
                    context_sent = True
                if protocol >= "2025-06-18":
                    result["structuredContent"] = data
            except (BridgeError, ValueError) as failure:
                code = failure.code if isinstance(failure, BridgeError) else "invalid_arguments"
                result = {"isError": True, "content": [{"type": "text", "text": f"{code}: {failure}"}]}
        else:
            error(request_id, -32601, "Method not found")
            continue
        send({"jsonrpc": "2.0", "id": request_id, "result": result})


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--endpoint", help="Alternate endpoint.json, for example from a portable Patchbay install")
    profile_options = parser.add_mutually_exclusive_group()
    profile_options.add_argument("--production-profile", type=Path, metavar="FILE",
                                 help="Load this Markdown profile for MCP")
    profile_options.add_argument("--no-production-profile", action="store_true",
                                 help="Serve MCP without a music production profile")
    wiki_options = parser.add_mutually_exclusive_group()
    wiki_options.add_argument("--production-wiki", type=Path, metavar="DIRECTORY",
                              help="Use README.md from this independent Production Wiki directory")
    wiki_options.add_argument("--no-production-wiki", action="store_true",
                              help="Serve MCP without Production Wiki notes")
    commands = parser.add_subparsers(dest="command", required=True)
    commands.add_parser("mcp", help="Serve MCP over stdio")
    commands.add_parser("tools", help="Print available tools and argument schemas")
    invoke = commands.add_parser("call", help="Call one tool and print its JSON result")
    invoke.add_argument("tool", choices=TOOLS_BY_NAME)
    arguments = invoke.add_mutually_exclusive_group()
    arguments.add_argument("--args", default="{}", help="JSON arguments")
    arguments.add_argument("--args-file", type=Path, help="UTF-8 JSON arguments file")
    args = parser.parse_args()

    if args.command == "tools":
        result = TOOLS
    else:
        try:
            endpoint = endpoint_path(args.endpoint)
            if args.command == "mcp":
                profile_path = args.production_profile or Path(__file__).with_name("production-profile.md")
                profile = "" if args.no_production_profile else read_markdown(
                    profile_path, required=args.production_profile is not None)
                wiki_index = None
                if not args.no_production_wiki:
                    wiki = args.production_wiki or Path.home() / "Documents/Bitwig Studio/Agent Bridge/Production Wiki"
                    wiki_index = wiki.resolve() / "README.md"
                run_mcp(endpoint, profile, wiki_index, require_wiki=args.production_wiki is not None)
                return 0
            raw = args.args_file.read_text(encoding="utf-8-sig") if args.args_file else args.args
            result = call(endpoint, args.tool, json.loads(raw))
        except (BridgeError, OSError, ValueError, KeyError) as error:
            print(error, file=sys.stderr)
            return 1
    sys.stdout.buffer.write((json.dumps(result, ensure_ascii=False, indent=2) + "\n").encode("utf-8"))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
