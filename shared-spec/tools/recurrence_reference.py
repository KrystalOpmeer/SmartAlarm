"""Reference implementation of the recurrence rules in shared-spec/recurrence-cases.json.

Python standard library only (zoneinfo + the tzdata package on Windows). It is written independently of the Kotlin
and Swift code, so the golden file is not produced by the code it tests.

Usage:
    python shared-spec/tools/recurrence_reference.py --write   # regenerate expected values from the inputs below
    python shared-spec/tools/recurrence_reference.py --check   # verify the checked-in file (CI)
"""

from __future__ import annotations

import argparse
import datetime as dt
import json
import pathlib
import sys
from zoneinfo import ZoneInfo

SPEC = pathlib.Path(__file__).resolve().parent.parent / "recurrence-cases.json"
DAYS = ["MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN"]
SEARCH_DAYS = 8  # a weekly rule always matches within 7 days after today

SEMANTICS = [
    "An alarm has a wall-clock time (hour, minute; second 0) and a set of repeat days. An empty set means one-off.",
    "nextOccurrence(now, zone) returns the earliest instant strictly after `now` at which the alarm rings, "
    "computed in `zone` (the device's current time zone).",
    "Candidates are calendar dates in `zone`, starting with the local date of `now`. A one-off alarm accepts any "
    "date. A repeating alarm accepts dates whose ISO weekday is in the set. Each date yields at most one instant.",
    "Gap (spring forward): if the wall time does not exist on that date, the alarm rings at the first valid local "
    "time after the gap, i.e. the instant the transition happens. It never rings later than that.",
    "Overlap (fall back): if the wall time exists twice on that date, the alarm rings at the earlier instant only.",
    "Instants are written in UTC as ISO-8601 with a trailing Z. Zones are IANA ids.",
]

# (id, description, hour, minute, repeatDays, now UTC, zone)
CASES = [
    ("basic-daily-tomorrow", "Daily 07:00, now 10:30 local: tomorrow", 7, 0, DAYS, "2027-01-04T05:00:00Z", "Asia/Kolkata"),
    ("one-off-later-today", "One-off later the same day", 22, 15, [], "2027-01-04T05:00:00Z", "Asia/Kolkata"),
    ("one-off-passed", "One-off whose time passed today: tomorrow", 6, 0, [], "2027-01-04T05:00:00Z", "Asia/Kolkata"),
    ("equal-to-now", "Now equals the alarm instant: strictly after, so tomorrow", 7, 0, DAYS, "2027-01-04T01:30:00Z", "Asia/Kolkata"),
    ("seconds-past-minute", "Now is 30 s past the alarm minute: tomorrow", 7, 0, DAYS, "2027-01-04T01:30:30Z", "Asia/Kolkata"),
    ("one-second-before", "One second before the alarm: today", 7, 0, DAYS, "2027-01-04T01:29:59Z", "Asia/Kolkata"),
    ("midnight-alarm-1s-before", "Alarm 00:00, now 23:59:59 local: in one second", 0, 0, DAYS, "2027-01-04T18:29:59Z", "Asia/Kolkata"),
    ("midnight-alarm-at-midnight", "Alarm 00:00, now exactly 00:00 local: next midnight", 0, 0, DAYS, "2027-01-04T18:30:00Z", "Asia/Kolkata"),
    ("late-alarm-from-midnight", "Alarm 23:59, now 00:00 local: same day", 23, 59, DAYS, "2027-01-04T18:30:00Z", "Asia/Kolkata"),
    ("weekly-same-day-passed", "Monday only, now Monday at the alarm time: next Monday", 7, 0, ["MON"], "2027-01-04T01:30:00Z", "Asia/Kolkata"),
    ("weekdays-from-friday", "Weekdays, now Friday evening: Monday", 7, 0, ["MON", "TUE", "WED", "THU", "FRI"], "2027-01-08T14:00:00Z", "Asia/Kolkata"),
    ("weekend-from-wednesday", "Weekend only, now Wednesday: Saturday", 9, 30, ["SAT", "SUN"], "2027-01-06T05:00:00Z", "Asia/Kolkata"),
    ("ny-before-transition", "New York, 01:00 on spring-forward day, before the gap", 1, 0, DAYS, "2027-03-14T05:00:00Z", "America/New_York"),
    ("ny-gap-0230", "New York, 02:30 does not exist on 14 Mar 2027: rings at 03:00 EDT", 2, 30, DAYS, "2027-03-14T05:00:00Z", "America/New_York"),
    ("ny-gap-0200", "New York, 02:00 is the first missing minute: rings at 03:00 EDT", 2, 0, DAYS, "2027-03-14T05:00:00Z", "America/New_York"),
    ("ny-gap-weekly-sunday", "New York, Sunday-only 02:45 in the gap", 2, 45, ["SUN"], "2027-03-10T12:00:00Z", "America/New_York"),
    ("ny-after-gap-0300", "New York, 03:00 on spring-forward day exists (EDT)", 3, 0, DAYS, "2027-03-14T05:00:00Z", "America/New_York"),
    ("ny-day-after-gap", "New York, day after spring forward is ordinary EDT", 2, 30, DAYS, "2027-03-14T12:00:00Z", "America/New_York"),
    ("ny-overlap-first", "New York, 01:30 exists twice on 7 Nov 2027: rings at the first (EDT)", 1, 30, DAYS, "2027-11-07T04:00:00Z", "America/New_York"),
    ("ny-overlap-no-second-ring", "New York, just after the first 01:30: next is tomorrow, not the second 01:30", 1, 30, DAYS, "2027-11-07T05:30:01Z", "America/New_York"),
    ("london-gap", "London, 01:30 on 28 Mar 2027 is in the gap: rings at 02:00 BST", 1, 30, DAYS, "2027-03-27T22:00:00Z", "Europe/London"),
    ("london-overlap", "London, 01:30 on 31 Oct 2027 exists twice: first (BST)", 1, 30, DAYS, "2027-10-30T22:00:00Z", "Europe/London"),
    ("sydney-overlap", "Sydney, 02:30 on 4 Apr 2027 exists twice: first (AEDT)", 2, 30, DAYS, "2027-04-03T12:00:00Z", "Australia/Sydney"),
    ("sydney-gap", "Sydney, 02:30 on 3 Oct 2027 is in the gap: rings at 03:00 AEDT", 2, 30, DAYS, "2027-10-02T12:00:00Z", "Australia/Sydney"),
    ("lord-howe-30min-gap", "Lord Howe, 30-minute DST gap 02:00-02:30 on 3 Oct 2027", 2, 15, DAYS, "2027-10-02T12:00:00Z", "Australia/Lord_Howe"),
    ("lord-howe-30min-overlap", "Lord Howe, 30-minute overlap 01:30-02:00 on 4 Apr 2027: first instant", 1, 45, DAYS, "2027-04-03T12:00:00Z", "Australia/Lord_Howe"),
    ("santiago-midnight-gap", "Santiago, DST starts at midnight on 5 Sep 2027: 00:30 rings at 01:00", 0, 30, DAYS, "2027-09-04T12:00:00Z", "America/Santiago"),
    ("santiago-midnight-alarm-gap", "Santiago, 00:00 does not exist on 5 Sep 2027", 0, 0, DAYS, "2027-09-04T12:00:00Z", "America/Santiago"),
    ("leap-day-daily", "Daily alarm rings on 29 Feb 2028", 7, 0, DAYS, "2028-02-28T18:00:00Z", "Asia/Kolkata"),
    ("leap-day-weekly", "Tuesday-only alarm, 29 Feb 2028 is a Tuesday", 7, 0, ["TUE"], "2028-02-28T05:00:00Z", "Asia/Kolkata"),
    ("non-leap-feb", "Daily alarm after 28 Feb 2027 goes to 1 Mar", 7, 0, DAYS, "2027-02-28T18:00:00Z", "Asia/Kolkata"),
    ("year-end", "Daily 07:00 from New Year's Eve", 7, 0, DAYS, "2027-12-31T18:00:00Z", "Asia/Kolkata"),
    ("tz-change-kolkata", "Same instant, device in Kolkata", 7, 0, DAYS, "2027-06-01T00:00:00Z", "Asia/Kolkata"),
    ("tz-change-los-angeles", "Same instant, device moved to Los Angeles", 7, 0, DAYS, "2027-06-01T00:00:00Z", "America/Los_Angeles"),
    ("tz-change-tokyo", "Same instant, device moved to Tokyo", 7, 0, DAYS, "2027-06-01T00:00:00Z", "Asia/Tokyo"),
    ("tz-change-weekday-shift-la", "Monday-only; Sunday evening in Los Angeles", 7, 0, ["MON"], "2027-06-07T01:00:00Z", "America/Los_Angeles"),
    ("tz-change-weekday-shift-tokyo", "Monday-only; same instant is Monday 10:00 in Tokyo, so next Monday", 7, 0, ["MON"], "2027-06-07T01:00:00Z", "Asia/Tokyo"),
    ("dateline-kiritimati", "UTC+14: 07:00 local", 7, 0, DAYS, "2027-06-01T00:00:00Z", "Pacific/Kiritimati"),
    ("dateline-pago-pago", "UTC-11: 07:00 local", 7, 0, DAYS, "2027-06-01T00:00:00Z", "Pacific/Pago_Pago"),
    ("utc-zone", "UTC zone", 6, 45, DAYS, "2027-06-01T06:45:00Z", "UTC"),
]


def parse_utc(s: str) -> dt.datetime:
    return dt.datetime.fromisoformat(s.replace("Z", "+00:00"))


def fmt_utc(t: dt.datetime) -> str:
    return t.astimezone(dt.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")


def is_valid_local(naive: dt.datetime, zone: ZoneInfo) -> bool:
    aware = naive.replace(tzinfo=zone, fold=0)
    back = aware.astimezone(dt.timezone.utc).astimezone(zone).replace(tzinfo=None)
    return back == naive


def resolve(naive: dt.datetime, zone: ZoneInfo) -> dt.datetime:
    """Wall time on a date -> instant, with the gap and overlap rules above."""
    if is_valid_local(naive, zone):
        return naive.replace(tzinfo=zone, fold=0).astimezone(dt.timezone.utc)  # fold=0 = earlier instant
    probe = naive
    for _ in range(24 * 60):  # walk forward minute by minute to the first valid wall time
        probe += dt.timedelta(minutes=1)
        if is_valid_local(probe, zone):
            # The first valid minute may be mid-gap-end; step back to the exact transition second.
            instant = probe.replace(tzinfo=zone, fold=0).astimezone(dt.timezone.utc)
            while (instant - dt.timedelta(seconds=1)).astimezone(zone).replace(tzinfo=None) >= naive:
                instant -= dt.timedelta(seconds=1)
            return instant
    raise ValueError("no valid time after gap")


def next_occurrence(hour: int, minute: int, days: list[str], now: dt.datetime, zone: ZoneInfo) -> dt.datetime:
    today = now.astimezone(zone).date()
    for offset in range(SEARCH_DAYS + 1):
        date = today + dt.timedelta(days=offset)
        if days and DAYS[date.weekday()] not in days:
            continue
        candidate = resolve(dt.datetime(date.year, date.month, date.day, hour, minute), zone)
        if candidate > now:
            return candidate
    raise ValueError("no occurrence found")


def build() -> dict:
    cases = []
    for cid, desc, hour, minute, days, now, zone in CASES:
        expected = next_occurrence(hour, minute, days, parse_utc(now), ZoneInfo(zone))
        cases.append({
            "id": cid,
            "description": desc,
            "alarm": {"hour": hour, "minute": minute, "repeatDays": days},
            "now": now,
            "zone": zone,
            "expected": fmt_utc(expected),
            "expectedLocal": expected.astimezone(ZoneInfo(zone)).isoformat(),
        })
    return {"version": 1, "semantics": SEMANTICS, "cases": cases}


def main() -> int:
    parser = argparse.ArgumentParser()
    group = parser.add_mutually_exclusive_group(required=True)
    group.add_argument("--write", action="store_true")
    group.add_argument("--check", action="store_true")
    args = parser.parse_args()
    data = build()
    text = json.dumps(data, indent=2, ensure_ascii=False) + "\n"
    if args.write:
        SPEC.write_text(text, encoding="utf-8", newline="\n")
        print(f"wrote {len(data['cases'])} cases to {SPEC}")
        return 0
    current = json.loads(SPEC.read_text(encoding="utf-8"))
    if current != data:
        print("recurrence-cases.json does not match the reference implementation", file=sys.stderr)
        return 1
    print(f"recurrence-cases.json OK ({len(data['cases'])} cases)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
