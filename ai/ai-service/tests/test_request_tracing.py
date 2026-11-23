import asyncio
import logging

import httpx
import pytest

from app.main import app


def test_request_id_is_logged_and_returned_without_query_or_body(caplog):
    from fastapi.testclient import TestClient

    with caplog.at_level(logging.INFO):
        response = TestClient(app).get('/health?token=secret354', headers={'X-Request-Id': 'req-354'})
    assert response.headers['X-Request-Id'] == 'req-354'
    assert 'req-354' in caplog.text
    assert 'secret354' not in '\n'.join(r.getMessage() for r in caplog.records if r.name.startswith('app.'))


@pytest.mark.asyncio
async def test_concurrent_requests_do_not_share_context(caplog):
    with caplog.at_level(logging.INFO):
        async with httpx.AsyncClient(transport=httpx.ASGITransport(app=app), base_url='http://test') as client:
            responses = await asyncio.gather(*[
                client.get('/health', headers={'X-Request-Id': f'req-{i}'}) for i in range(12)
            ])
    assert [r.headers['X-Request-Id'] for r in responses] == [f'req-{i}' for i in range(12)]
    completed = [r.getMessage() for r in caplog.records if r.name == 'app.tracing']
    assert len(completed) == 12
    for i in range(12):
        assert sum(f'requestId=req-{i} ' in line for line in completed) == 1


@pytest.mark.parametrize('request_id', ['', 'x' * 65, 'bad value', 'bad\nvalue'])
def test_invalid_request_ids_are_not_echoed(request_id):
    from fastapi.testclient import TestClient

    response = TestClient(app).get('/health', headers={'X-Request-Id': request_id})
    import re
    assert re.fullmatch(r'[A-Za-z0-9_-]{1,64}', response.headers['X-Request-Id'])
    assert response.headers['X-Request-Id'] != request_id


@pytest.mark.asyncio
async def test_failure_logs_keep_id_and_context_is_reset(caplog):
    from app.tracing import RequestTracingMiddleware, request_id

    async def broken(scope, receive, send):
        logging.getLogger('app.main').warning('safe failure')
        raise RuntimeError('not logged secret')

    async def unused(*args):
        pass

    middleware = RequestTracingMiddleware(broken)
    with caplog.at_level(logging.INFO), pytest.raises(RuntimeError):
        await middleware({'type': 'http', 'headers': [(b'x-request-id', b'req-failure')]}, unused, unused)
    assert request_id.get() == '-'
    assert 'requestId=req-failure safe failure' in caplog.text
    assert 'status=500' in caplog.text
    assert 'not logged secret' not in caplog.text


@pytest.mark.asyncio
async def test_interleaved_application_logs_keep_each_request_context(caplog):
    from app.tracing import RequestTracingMiddleware, request_id

    ready = asyncio.Event()
    count = 0

    async def application(scope, receive, send):
        nonlocal count
        count += 1
        if count == 2:
            ready.set()
        await ready.wait()
        logging.getLogger('app.main').warning('inside %s', scope['marker'])
        await send({'type': 'http.response.start', 'status': 200, 'headers': []})

    async def unused(*args):
        pass

    middleware = RequestTracingMiddleware(application)
    with caplog.at_level(logging.INFO):
        await asyncio.gather(*[
            middleware({'type': 'http', 'headers': [(b'x-request-id', key.encode())], 'marker': key}, unused, unused)
            for key in ('one', 'two')
        ])
    assert 'requestId=one inside one' in caplog.text
    assert 'requestId=two inside two' in caplog.text
    assert request_id.get() == '-'
