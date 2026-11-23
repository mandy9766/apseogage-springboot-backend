"""Request-local correlation without logging prompts, bodies, URLs or credentials."""

from contextvars import ContextVar
import logging
import re
from time import monotonic
from uuid import uuid4

from starlette.datastructures import MutableHeaders

request_id: ContextVar[str] = ContextVar('request_id', default='-')
log = logging.getLogger(__name__)


class RequestTraceFilter(logging.Filter):
    def filter(self, record):
        record.request_id = request_id.get()
        # Include it in the message too: uvicorn and test/host formatters differ.
        record.msg = f'requestId={record.request_id} {record.getMessage()}'
        record.args = ()
        return True


class RequestTracingMiddleware:
    def __init__(self, app):
        self.app = app

    async def __call__(self, scope, receive, send):
        if scope['type'] != 'http':
            return await self.app(scope, receive, send)
        headers = [v.decode('latin-1') for k, v in scope['headers'] if k.lower() == b'x-request-id']
        raw = headers[0] if len(headers) == 1 else ''
        identifier = raw if re.fullmatch(r'[A-Za-z0-9_-]{1,64}', raw) else str(uuid4())
        token = request_id.set(identifier)
        started = monotonic()
        status = 500

        async def traced_send(message):
            nonlocal status
            if message['type'] == 'http.response.start':
                status = message['status']
                MutableHeaders(scope=message)['X-Request-Id'] = identifier
            await send(message)

        try:
            await self.app(scope, receive, traced_send)
        finally:
            # Route templates omit user path/query data. Unmatched paths are never logged.
            route = getattr(scope.get('route'), 'path', 'unmatched')
            try:
                log.info('requestId=%s ai.http.completed route=%s status=%d durationMs=%d',
                         identifier, route, status, int((monotonic() - started) * 1000))
            finally:
                request_id.reset(token)


def configure_app_logging():
    """Only our own loggers; don't change third-party or uvicorn logging policy."""
    application = logging.getLogger('app')
    if not application.hasHandlers():
        handler = logging.StreamHandler()
        handler.setFormatter(logging.Formatter('%(asctime)s %(levelname)s %(name)s %(message)s'))
        application.addHandler(handler)
    application.setLevel(logging.INFO)
    for name in ('app.main', 'app.api.routes', 'app.reduction_graph', 'app.llm.prompts'):
        logger = logging.getLogger(name)
        if not any(isinstance(f, RequestTraceFilter) for f in logger.filters):
            logger.addFilter(RequestTraceFilter())
    log.setLevel(logging.INFO)
