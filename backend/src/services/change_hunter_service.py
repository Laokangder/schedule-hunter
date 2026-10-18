import re
from datetime import date, datetime, timedelta, timezone
from typing import Dict, List, Optional, Tuple

from src.db.task_repo import TaskRepository


class ChangeHunterService:
    def __init__(self):
        self.task_repo = TaskRepository()

    @staticmethod
    def _normalize(value: Optional[str]) -> str:
        return re.sub(r"\s+", "", (value or "").strip().lower())

    @classmethod
    def _core_title(cls, value: Optional[str]) -> str:
        normalized = cls._normalize(value)
        return re.sub(r"^(?:召开|参加|进行|安排|举行|去|要|准备|计划)", "", normalized)

    @staticmethod
    def _chinese_number(value: str) -> Optional[int]:
        if value.isdigit():
            return int(value)
        digits = {"零": 0, "〇": 0, "一": 1, "二": 2, "两": 2, "三": 3, "四": 4,
                  "五": 5, "六": 6, "七": 7, "八": 8, "九": 9}
        if value in digits:
            return digits[value]
        if "十" in value:
            tens, ones = value.split("十", 1)
            return digits.get(tens, 1) * 10 + digits.get(ones, 0)
        return None

    @staticmethod
    def _parse_time(value: Optional[str]) -> Optional[datetime]:
        if not value:
            return None
        try:
            parsed = datetime.fromisoformat(value.replace("Z", "+00:00"))
            return parsed if parsed.tzinfo is not None else parsed.replace(tzinfo=timezone.utc)
        except (TypeError, ValueError):
            return None

    @staticmethod
    def _reference_text(source_text: str) -> str:
        return re.split(r"推迟|延后|提前|改到|改为|换到|地点改|时间改|取消|不用开|不开了|作废", source_text, 1)[0]

    @classmethod
    def _reference_date(cls, text: str) -> Optional[date]:
        now = datetime.now(timezone(timedelta(hours=8)))
        if "后天" in text:
            return (now + timedelta(days=2)).date()
        if "明天" in text:
            return (now + timedelta(days=1)).date()
        if "今天" in text:
            return now.date()
        match = re.search(r"(\d{1,2})月(\d{1,2})[日号]?", text)
        if not match:
            return None
        try:
            value = now.replace(month=int(match.group(1)), day=int(match.group(2))).date()
            return value if value >= now.date() else value.replace(year=value.year + 1)
        except ValueError:
            return None

    @classmethod
    def _reference_clock(cls, text: str) -> Optional[Tuple[int, int]]:
        match = re.search(
            r"(上午|中午|下午|晚上|凌晨)?\s*"
            r"([0-9]{1,2}|[零〇一二两三四五六七八九十]{1,3})(?:点|时|:)"
            r"(半|[0-9零〇一二两三四五六七八九十]{1,3}分?)?",
            text,
        )
        if not match:
            return None
        period, hour_text, minute_text = match.groups()
        hour = cls._chinese_number(hour_text)
        minute = 30 if minute_text == "半" else cls._chinese_number((minute_text or "0").rstrip("分"))
        if hour is None or minute is None:
            return None
        if period in {"下午", "晚上"} and hour < 12:
            hour += 12
        elif period == "中午" and hour < 11:
            hour += 12
        elif period == "凌晨" and hour == 12:
            hour = 0
        return (hour, minute) if 0 <= hour <= 23 and 0 <= minute <= 59 else None

    def _match_task(self, source_text: str, parsed: Dict) -> Tuple[Optional[str], float]:
        active = [
            task for task in self.task_repo.get_all_tasks()
            if task.get("status") not in {"completed", "expired", "cancelled"}
        ]
        if not active:
            return None, 0.0

        source_norm = self._normalize(source_text)
        title_norm = self._core_title(parsed.get("title"))
        reference = self._reference_text(source_text)
        reference_date = self._reference_date(reference)
        reference_clock = self._reference_clock(reference)
        scored: List[Tuple[float, Dict]] = []

        for task in active:
            score = 0.0
            task_title = self._core_title(task.get("title"))
            if title_norm and task_title:
                if title_norm == task_title:
                    score += 0.6
                elif len(min(title_norm, task_title, key=len)) >= 2 and (title_norm in task_title or task_title in title_norm):
                    score += 0.45
            if task_title and task_title in source_norm:
                score = max(score, 0.7)

            task_start = self._parse_time(task.get("start_time"))
            if task_start and reference_date:
                score += 0.2 if task_start.astimezone(timezone(timedelta(hours=8))).date() == reference_date else -0.4
            if task_start and reference_clock:
                local_start = task_start.astimezone(timezone(timedelta(hours=8)))
                task_minutes = local_start.hour * 60 + local_start.minute
                reference_minutes = reference_clock[0] * 60 + reference_clock[1]
                score += 0.25 if abs(task_minutes - reference_minutes) <= 10 else -0.35
            scored.append((score, task))

        scored.sort(key=lambda item: item[0], reverse=True)
        if not scored or scored[0][0] < 0.55:
            return None, 0.0
        if len(scored) > 1 and scored[0][0] - scored[1][0] < 0.1:
            return None, 0.0
        return scored[0][1].get("task_id"), min(scored[0][0], 1.0)

    @classmethod
    def _relative_shift(cls, source_text: str) -> Optional[timedelta]:
        match = re.search(r"(推迟|延后|提前)(?:了)?\s*([0-9零〇一二两三四五六七八九十]+)\s*(分钟|小时|天)", source_text)
        if not match:
            return None
        amount = cls._chinese_number(match.group(2))
        if not amount or amount <= 0:
            return None
        unit = match.group(3)
        delta = timedelta(minutes=amount) if unit == "分钟" else timedelta(hours=amount) if unit == "小时" else timedelta(days=amount)
        return -delta if match.group(1) == "提前" else delta

    def analyze(
        self,
        source_text: str,
        parsed: Optional[Dict] = None,
        intent_type: Optional[str] = None,
        target_task_id: Optional[str] = None,
        changes: Optional[Dict] = None,
        match_confidence: float = 0.0,
    ) -> Dict:
        parsed = dict(parsed or {})
        detected_intent = intent_type
        if not detected_intent:
            if re.search(r"取消|不用开|不开了|作废", source_text):
                detected_intent = "cancel"
            elif re.search(r"推迟|延后|提前|改到|改为|换到|地点改|时间改", source_text):
                detected_intent = "update"
            else:
                detected_intent = "create"

        matched_target = target_task_id
        matched_confidence = match_confidence
        if detected_intent in {"update", "cancel"} and not matched_target:
            matched_target, matched_confidence = self._match_task(source_text, parsed)

        matched_task = self.task_repo.get_task_by_id(matched_target) if matched_target else None
        detected_changes = dict(changes or {})
        if detected_intent == "update" and matched_task:
            location_match = re.search(r"(?:地点)?(?:改到|改为|换到)\s*([^，,。.!！？]+)", source_text)
            has_time_change = bool(re.search(r"(?:推迟|延后|提前|时间改|改到).*?(?:点|时|:\d{1,2})", source_text))
            if location_match and not has_time_change:
                detected_changes.setdefault("location", location_match.group(1).strip())
            shift = self._relative_shift(source_text)
            if shift and matched_task:
                old_start = self._parse_time(matched_task.get("start_time"))
                old_end = self._parse_time(matched_task.get("end_time"))
                if old_start and old_end:
                    detected_changes.setdefault("start_time", (old_start + shift).isoformat())
                    detected_changes.setdefault("end_time", (old_end + shift).isoformat())
            elif has_time_change and parsed.get("start_time"):
                detected_changes.setdefault("start_time", parsed["start_time"])
                if parsed.get("end_time"):
                    detected_changes.setdefault("end_time", parsed["end_time"])

        return {
            "intent_type": detected_intent,
            "target_task_id": matched_target,
            "changes": detected_changes,
            "match_confidence": matched_confidence,
        }
