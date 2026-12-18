"""Internal entry point used by the Java CLI and execution image."""

import sys

from .compare import main as compare


def main(argv=None):
    args = sys.argv[1:] if argv is None else argv
    if args[:1] != ["compare"]:
        print(
            "Use the WITCheck Java CLI. This worker accepts only 'compare'.",
            file=sys.stderr,
        )
        return 2
    return compare(args[1:])


if __name__ == "__main__":
    sys.exit(main())
