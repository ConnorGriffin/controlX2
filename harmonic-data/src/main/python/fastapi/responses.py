"""The stand-in's responses: a route's content and status, unrendered."""


class JSONResponse:
    def __init__(self, content=None, status_code=200, **kwargs):
        self.content = content
        self.status_code = status_code


FileResponse = PlainTextResponse = JSONResponse
