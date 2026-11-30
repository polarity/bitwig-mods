"""Export Dettato's note tracks for Bitwig, with times in the render's seconds."""

import argparse
import base64
import sys
from pathlib import Path


def write_notes(tracks, output):
    with output.open("w", encoding="utf-8", newline="\n") as stream:
        for track in tracks:
            if len(track.notes) == 0:
                continue
            name = track.name or ("Drums" if track.is_drum else "Instrument")
            encoded = base64.b64encode(name.encode("utf-8")).decode("ascii")
            stream.write(f"track\t{encoded}\t{10 if track.is_drum else 1}\n")
            for start, end, key, velocity in track.notes:
                stream.write(f"{float(start)}\t{float(end)}\t{int(key)}\t{int(velocity)}\n")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("operation", choices=("setup", "transcribe"))
    parser.add_argument("audio", nargs="?", type=Path)
    parser.add_argument("output", nargs="?", type=Path)
    args = parser.parse_args()

    import torch
    from dettato import Dettato

    torch.set_num_threads(min(8, torch.get_num_threads()))
    model = Dettato.from_pretrained("cpu")
    if args.operation == "transcribe":
        write_notes(model.transcribe(str(args.audio)).tracks, args.output)


if __name__ == "__main__":
    try:
        main()
    except Exception as error:
        print(f"Dettato error: {error}", file=sys.stderr)
        raise
