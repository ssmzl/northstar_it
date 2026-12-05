"""日志：控制台输出带 traceId，避免记录敏感内容。"""

import logging
import sys

from app.core.trace import current_trace_id

_LOG_FORMAT = "%(asctime)s %(levelname)-5s [%(trace_id)s] %(name)s - %(message)s"


class TraceIdFilter(logging.Filter):
    def filter(self, record: logging.LogRecord) -> bool:
        record.trace_id = current_trace_id() or "-"
        return True


def setup_logging(level: str) -> None:
    handler = logging.StreamHandler(sys.stdout)
    handler.setFormatter(logging.Formatter(_LOG_FORMAT))
    handler.addFilter(TraceIdFilter())

    root = logging.getLogger()
    root.handlers.clear()
    root.addHandler(handler)
    root.setLevel(level.upper())
