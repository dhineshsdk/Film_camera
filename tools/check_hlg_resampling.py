"""Host numerical fixtures for the HLG shader, using its sampling expressions.

Requires only Python 3; optional --glslc PATH also compiles the shader in a
workspace temporary directory. This is not a GPU or MediaCodec runtime test.
"""
import argparse
import math
from pathlib import Path
import re
from types import SimpleNamespace
import subprocess
import tempfile


class Vec(tuple):
    def __new__(cls, *values):
        if len(values) == 1 and isinstance(values[0], (tuple, list)):
            values = tuple(values[0])
        return super().__new__(cls, values)

    def op(self, other, fn):
        rhs = other if isinstance(other, tuple) else (other,) * len(self)
        return Vec(*(fn(a, b) for a, b in zip(self, rhs)))

    def __add__(self, other): return self.op(other, lambda a, b: a + b)
    def __sub__(self, other): return self.op(other, lambda a, b: a - b)
    def __mul__(self, other): return self.op(other, lambda a, b: a * b)
    def __truediv__(self, other): return self.op(other, lambda a, b: a / b)
    def __radd__(self, other): return self + other
    def __rsub__(self, other): return self.op(other, lambda a, b: b - a)
    def __rmul__(self, other): return self * other

    def __getattr__(self, name):
        indices = {'x': 0, 'y': 1, 'xy': (0, 1), 'zw': (2, 3), 'rgb': (0, 1, 2)}[name]
        return Vec(*(self[i] for i in indices)) if isinstance(indices, tuple) else self[indices]


def vec(n, integer=False):
    def construct(*values):
        v = Vec(*values)
        if len(v) == 1: v = Vec(*([v[0]] * n))
        return Vec(*(int(x) if integer else float(x) for x in v))
    return construct


def unary(fn, value):
    return Vec(*(fn(x) for x in value)) if isinstance(value, Vec) else fn(value)


def clamp(v, lo, hi):
    return v.op(lo, max).op(hi, min)


def split_top(text):
    depth, start = 0, 0
    for i, char in enumerate(text):
        depth += (char == '(') - (char == ')')
        if char == ',' and depth == 0:
            yield text[start:i]
            start = i + 1
    yield text[start:]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--glslc')
    args = parser.parse_args()
    root = Path(__file__).resolve().parents[1]
    shader = root / 'phase1-skeleton/src/main/cpp/shaders/encode_hlg.comp'
    source = re.sub(r'//[^\n]*', '', shader.read_text())
    env = {'vec2': vec(2), 'vec3': vec(3), 'ivec2': vec(2, True),
           'floor': lambda v: unary(math.floor, v),
           'sqrt': lambda v: unary(math.sqrt, v),
           'log': lambda v: unary(math.log, v),
           'max': lambda a, b: a.op(b, max) if isinstance(a, Vec) else max(a, b),
           'dot': lambda a, b: sum(x * y for x, y in zip(a, b)),
           'pow': lambda v, p: v.op(p, pow) if isinstance(v, Vec) else pow(v, p),
           'step': lambda edge, v: v.op(edge, lambda x, e: float(x >= e)),
           'mix': lambda a, b, t: a * (1 - t) + b * t, 'clamp': clamp}

    def evaluate(expression, local):
        if '?' in expression:
            condition, rest = expression.split('?', 1)
            yes, no = rest.split(':', 1)
            return evaluate(yes if evaluate(condition, local) else no, local)
        return eval(expression, {'__builtins__': {}}, {**env, **local})

    eotf = re.search(r'vec3 srgbEotf\(vec3 v\)\s*\{(.*?)\}', source, re.S).group(1)

    def decode(v):
        local = {'v': v}
        for statement in eotf.split(';'):
            statement = statement.strip()
            if statement.startswith('return '): return evaluate(statement[7:], local)
            if statement: local['v'] = evaluate(statement.split('=', 1)[1], local)
        raise AssertionError('Missing EOTF return')

    env['srgbEotf'] = decode
    hlg_body = re.search(r'vec3 hlgOetf\(vec3 e\)\s*\{(.*?)\}', source, re.S).group(1)

    def hlg(e):
        local = {'e': e}
        for statement in hlg_body.split(';'):
            statement = statement.strip()
            if statement.startswith('return '): return evaluate(statement[7:], local)
            if not statement: continue
            statement = re.sub(r'^(?:const )?(?:float|vec3)\s+', '', statement)
            for assignment in split_top(statement):
                name, expression = assignment.split('=', 1)
                local[name.strip()] = evaluate(expression, local)
        raise AssertionError('Missing HLG OETF return')

    class Matrix:
        def __init__(self, values): self.values = values
        def __mul__(self, v):
            return Vec(*(sum(self.values[c * 3 + r] * v[c] for c in range(3)) for r in range(3)))

    matrix = re.search(r'const mat3 m709to2020 = mat3\((.*?)\);', source, re.S).group(1)
    matrix = Matrix([float(v.strip()) for v in matrix.split(',')])
    transform = {name: re.search(r'(?:vec3|float) ' + name + r' = (.*?);', source).group(1)
                 for name in ('disp', 'yd', 'scene')}

    def encode(linear709):
        local = {'linear709': linear709, 'm709to2020': matrix}
        for name, expression in transform.items(): local[name] = evaluate(expression, local)
        return hlg(local['scene'])

    fetch_expr = re.search(r'vec3 fetch\(ivec2 q\)\s*\{\s*return (.*?);', source, re.S).group(1)
    sampling = 'vec2 uv' + source.split('void main()', 1)[1].split('vec2 uv', 1)[1].split('const mat3', 1)[0]
    declarations = re.findall(r'(?:vec2|ivec2|vec3)\s+([^;]+);', sampling)
    assert 'm709to2020 * linear709' in source and 'srgbEotf(linear709)' not in source

    def sample(image, dst, rect, p):
        height, width = len(image), len(image[0])
        pc = SimpleNamespace(srcSize=Vec(width, height), dstSize=Vec(*dst), srcRect=Vec(*rect))

        def load(_, q):
            assert 0 <= q.x < width and 0 <= q.y < height, 'Out-of-image fetch'
            return Vec(*image[int(q.y)][int(q.x)], 1.0)

        local = {'p': Vec(*p), 'pc': pc, 'u_src': None, 'imageLoad': load}
        local['fetch'] = lambda q: evaluate(fetch_expr, {**local, 'q': q})
        for declaration in declarations:
            for assignment in split_top(declaration):
                name, expression = assignment.split('=', 1)
                local[name.strip()] = evaluate(expression, local)
        return local['linear709']

    def close(actual, expected):
        assert len(actual) == len(expected)
        assert all(math.isfinite(a) and abs(a - b) < 1e-10 for a, b in zip(actual, expected)), (actual, expected)

    midpoint = sample([[(0, 0, 0), (1, 1, 1)]], (1, 1), (0, 0, 2, 1), (0, 0))
    close(midpoint, (0.5, 0.5, 0.5))
    close(encode(Vec(0, 0, 0)), (0, 0, 0))
    close(encode(Vec(1, 1, 1)), (0.7498773651026114,) * 3)
    old_midpoint = ((0.5 + 0.055) / 1.055) ** 2.4
    assert abs(old_midpoint - 0.21404114048223255) < 1e-12

    # Independent scalar reference, rather than the shader expression evaluator.
    def reference_decode(v):
        v = max(0, min(1, v))
        return v / 12.92 if v < 0.04045 else ((v + 0.055) / 1.055) ** 2.4

    def reference(image, dst, rect, p):
        sx, sy = [rect[k] + ((p[k] + 0.5) / dst[k]) * rect[k + 2] - 0.5 for k in range(2)]
        x0, y0 = math.floor(sx), math.floor(sy)
        result = [0.0] * 3
        for dx, wx in ((0, 1 - (sx - x0)), (1, sx - x0)):
            for dy, wy in ((0, 1 - (sy - y0)), (1, sy - y0)):
                pixel = image[max(0, min(len(image) - 1, y0 + dy))][max(0, min(len(image[0]) - 1, x0 + dx))]
                for c in range(3): result[c] += wx * wy * reference_decode(pixel[c])
        return result

    cases = 1
    for value in (0, 0.018, 0.04045, 0.18, 0.5, 1):
        image = [[(value,) * 3] * 3 for _ in range(2)]
        for p in ((0, 0), (2, 3), (4, 6)):
            close(sample(image, (5, 7), (0, 0, 3, 2), p), (reference_decode(value),) * 3)
            cases += 1
    image = [[(x / 4, y / 2, ((x + y) % 3) / 2) for x in range(5)] for y in range(3)]
    for dst, rect in (((7, 5), (0, 0, 5, 3)), ((3, 7), (1, 0, 3, 3)),
                      ((9, 3), (0, 1, 5, 1)), ((1, 1), (0, 0, 5, 3))):
        for y in range(dst[1]):
            for x in range(dst[0]):
                actual = sample(image, dst, rect, (x, y))
                close(actual, reference(image, dst, rect, (x, y)))
                assert all(0 <= c <= 1 for c in actual)
                assert all(math.isfinite(c) and 0 <= c <= 1 for c in encode(actual))
                cases += 1
    if args.glslc:
        with tempfile.TemporaryDirectory(prefix='hlg-fixture-', dir=root) as tmp:
            subprocess.run([args.glslc, '-fshader-stage=compute', str(shader), '-o', str(Path(tmp) / 'encode_hlg.spv')], check=True)
        print('GLSL compilation passed.')
    print(f'PASS: {cases} source-driven samples: linear midpoint, neutral parity, colors, odd sizes and crop/image edges.')
    print('Host fixture only; no device, codec, expanded latitude or log-look validation.')


if __name__ == '__main__':
    main()
