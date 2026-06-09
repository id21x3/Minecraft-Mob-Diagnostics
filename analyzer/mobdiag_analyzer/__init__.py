"""Offline analyzer for Mob Diagnostics sessions.

Reads the JSONL / CSV / summary files written by the client mod and provides
reporting, charts, session comparison and effective-parameter fitting. It is the
project's "Research Mode": it never talks to a server — it only reasons about the
observations the client already recorded.
"""

__version__ = "0.1.0"
