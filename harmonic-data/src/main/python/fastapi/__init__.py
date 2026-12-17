"""A stand-in for FastAPI, so the harmonic server's own app can be built on the
phone and its route functions called directly, with no HTTP (``harmonic_data.insights``).

The server imports FastAPI only inside ``create_app``. These are just the names it
uses there: the app records each route's function by method and path, and the rest
do nothing. No request ever reaches a route through here; the phone calls the
functions with their arguments.
"""


class HTTPException(Exception):
    def __init__(self, status_code, detail=None, headers=None):
        super().__init__(status_code, detail)
        self.status_code = status_code
        self.detail = detail


class _State:
    pass


class FastAPI:
    def __init__(self, *args, **kwargs):
        self.state = _State()
        self.routes = {}

    def _route(self, method):
        def register(path, *args, **kwargs):
            def keep(fn):
                self.routes[(method, path)] = fn
                return fn
            return keep
        return register

    def get(self, path, *args, **kwargs):
        return self._route("GET")(path)

    def put(self, path, *args, **kwargs):
        return self._route("PUT")(path)

    def post(self, path, *args, **kwargs):
        return self._route("POST")(path)

    def patch(self, path, *args, **kwargs):
        return self._route("PATCH")(path)

    def delete(self, path, *args, **kwargs):
        return self._route("DELETE")(path)

    def middleware(self, *args, **kwargs):
        return lambda fn: fn

    def exception_handler(self, *args, **kwargs):
        return lambda fn: fn

    def add_api_route(self, *args, **kwargs):
        pass

    def mount(self, *args, **kwargs):
        pass


class BackgroundTasks:
    """Holds the tasks a route leaves for after its response; the caller runs them."""

    def __init__(self):
        self.tasks = []

    def add_task(self, fn, *args, **kwargs):
        self.tasks.append((fn, args, kwargs))


def Body(*args, **kwargs):
    return None


def Depends(*args, **kwargs):
    return None


def Header(*args, **kwargs):
    return None


class _QueryParams(dict):
    def getlist(self, key):
        return [self[key]] if key in self else []


class Request:
    """A request with query parameters only: what the case-file routes read."""

    def __init__(self, query=None):
        self.query_params = _QueryParams(query or {})
