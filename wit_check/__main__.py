"""Allow running as `python3 -m wit_check`."""

import sys

from wit_check.cli import main

if __name__ == "__main__":
    sys.exit(main())
