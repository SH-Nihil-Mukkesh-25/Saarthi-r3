# Adapted from Maga (github.com/SiddarthAA/maga), MIT License, (c) 2026 Siddartha Aralakuppe Yogesha.
# mypy: ignore-errors
"""Dose log status read for a question (no LLM)."""

from __future__ import annotations

import json
from datetime import datetime, timedelta

from .contracts import ContextItem
from .lexicon import DAY, PARTS, T_WEEK, TZ, WEEKDAYS, _fset, _hour_of, _local, fold
from .store import NS


class DoseMixin:
    """Engine methods: doses. Composed into Engine in engine.py."""

    def _dose_status(self, ns: NS, owner: str, now: float, toks: list[str] = (), rng=None):
        """The dose log, read for the question (no LLM). One clock: the local date in CONTEXT_TZ (IST) from the single
        `now` of this retrieve. A dose belongs to the day it was DUE: a 21:00 dose logged (or escalated as missed)
        at 03:35 is last night's dose, whichever question asks.
        - which day: the day she names ('kal', 'yesterday', 'Wednesday', a date), else today;
        - which doses: a part of the day ('subah wali', 'raat ki') keeps only the medicines due then;
        - per medicine: taken (late if >60 min after its time) / missed / not logged yet, with the time;
        - today: the next dose due; 'this week' / 'kitni chhooti': per-medicine counts over the last 7 days."""
        d_now = _local(now)
        today_date = d_now.date()
        s = set(toks)
        part = next((PARTS[t] for t in toks if t in PARTS), None)
        target = _local(rng[0] + 1).date() if rng and rng[1] - rng[0] <= 2 * DAY else today_date
        today = target == today_date
        label = (
            "Today"
            if today
            else "Yesterday"
            if (today_date - target).days == 1
            else f"{datetime(target.year, target.month, target.day):%a %d %b}"
        )
        week = bool(s & T_WEEK) or bool(s & _fset("miss missed missing chhooti chhuti chooti छूटी"))
        meds = []
        for f in ns.profile_rows:
            if ns.kind[f] != "medication" or ns.until[f] <= now:
                continue
            m = ns.meta[f]
            name = str(m.get("name") or m.get("title") or (m.get("entities") or [""])[0] or ns.text[f][:60])
            times = m.get("times") or m.get("schedule") or []
            times = times if isinstance(times, list) else [times]
            hours = [h for h in (_hour_of(str(t)) for t in times) if h is not None]
            days = {WEEKDAYS[t] for t in fold(" ".join(map(str, [m.get("days") or "", *times]))) if t in WEEKDAYS}
            if part and hours and not any(part[0] <= h < part[1] or part[0] <= h + 24 < part[1] for h in hours):
                continue
            meds.append((f, m, name, fold(name)[:1], hours, days, f"{name} {m.get('dose') or ''}".strip()))

        def due_of(e, hours):
            """(due date, due hour) the event belongs to: the nearest scheduled time on its day or the day before,
            allowing a dose to be logged up to 3 h early; without a schedule, the event's own date."""
            t = _local(ns.when[e])
            if not hours:
                return t.date(), None
            best = None
            for back in (0, 1):
                dd = t.date() - timedelta(days=back)
                for h in hours:
                    due = datetime(dd.year, dd.month, dd.day, int(h), int(h % 1 * 60), tzinfo=TZ)
                    gap = (t - due).total_seconds()
                    if gap >= -3 * 3600 and (best is None or abs(gap) < abs(best[0])):
                        best = (gap, dd, h)
            return (best[1], best[2]) if best else (t.date(), None)

        def events(key, hours, dates):
            out = []
            for e in ns.doses:
                if ns.when[e] > now + 1 or fold(str(ns.meta[e].get("medication") or ""))[:1] != key:
                    continue
                dd, dh = due_of(e, hours)
                if dd in dates and (not part or dh is None or part[0] <= dh < part[1] or part[0] <= dh + 24 < part[1]):
                    out.append(e)
            return sorted(out, key=lambda e: ns.when[e])

        nxt = []
        for f, m, name, key, hours, days, lab in meds:
            if days and target.weekday() not in days:
                continue  # a weekly medicine on another day
            evs = events(key, hours, {target})
            due = ", ".join(f"{int(h):02d}:{int(h % 1 * 60):02d}" for h in hours) or (", ".join(map(str, m.get("times") or [])) or "")
            if evs:
                e = evs[-1]
                st = ns.meta[e].get("status") or "taken"
                t = _local(ns.when[e])
                late = (
                    st == "taken"
                    and hours
                    and due_of(e, hours)[1] is not None
                    and ((t - datetime(*due_of(e, hours)[0].timetuple()[:3], tzinfo=TZ)).total_seconds() / 3600 - due_of(e, hours)[1] > 1.0)
                )
                when = f"{t:%I:%M %p}" + ("" if t.date() == target else f" on {t:%a}")
                text = f"{label} ({owner}): {lab} - {st}{' late' if late else ''} at {when}" + (f" (due {due})." if due else ".")
                yield ContextItem(text, "dose_status", ns.src[e] or f"fact:{ns.ids[e]}", 1.0), ns.ids[e]
            else:
                if today:
                    overdue = hours and any(h <= d_now.hour + d_now.minute / 60 for h in hours)
                    word = "not logged yet, was due" if overdue else "not taken yet, due"
                else:
                    word = "no dose logged, was due"
                text = f"{label} ({owner}): {lab} - {word} {due}." if due else f"{label} ({owner}): {lab} - {word.split(',')[0]}."
                yield ContextItem(text, "dose_status", ns.src[f] or f"fact:{ns.ids[f]}", 1.0), None
            if today:
                for h in hours:
                    if h > d_now.hour + d_now.minute / 60:
                        nxt.append((h, lab))
        if today and nxt:
            h, lab = min(nxt)
            yield ContextItem(f"Next dose ({owner}): {lab} at {int(h):02d}:{int(h % 1 * 60):02d}.", "dose_status", "next-dose", 1.0), None
        if week:
            last7 = {today_date - timedelta(days=i) for i in range(7)}
            for f, m, name, key, hours, days, lab in meds:
                evs = events(key, hours, last7)
                st = [ns.meta[e].get("status") or "taken" for e in evs]
                missed_days = [f"{due_of(e, hours)[0]:%a}" for e in evs if (ns.meta[e].get("status") or "") == "missed"]
                yield (
                    ContextItem(
                        f"Last 7 days ({owner}): {lab} - taken {st.count('taken')}, missed {st.count('missed')}"
                        + (f" ({', '.join(missed_days)})" if missed_days else "")
                        + ".",
                        "dose_status",
                        "week-doses",
                        1.0,
                    ),
                    None,
                )

    @staticmethod
    def _doses_near(ns: NS, medication, ts: float, window: float = 3600, extracted_only: bool = False) -> list[int]:
        """Live dose_events for the same medicine (first word, folded) within +-window seconds of ts."""
        key = fold(str(medication or ""))[:1]
        out = []
        for fid, raw, src in ns.db.execute(
            "select id, meta, src from fact where kind='dose_event' and superseded_by is null and observed between ? and ?",
            (ts - window, ts + window),
        ):
            if extracted_only and not str(src or "").startswith("extract:"):
                continue
            if key and fold(str(json.loads(raw or "{}").get("medication") or ""))[:1] == key:
                out.append(fid)
        return out

    def has_dose_near(self, tenant: str, user: str, medication, ts: float, window: float = 3600) -> bool:
        return bool(self._doses_near(self.ns(tenant, user), medication, ts, window))
