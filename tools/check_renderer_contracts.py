"""Host-only dispatch/SPIR-V contract checks; does not validate GPU rendering.

Run with Python 3 and --glslc PATH (Android NDK shader-tools glslc).
Compiles into a temporary directory, leaving checked-in generated assets alone.
"""
import argparse
from pathlib import Path
import re
import struct
import subprocess
import tempfile


def local_size(binary):
    words = struct.unpack('<%dI' % (len(binary) // 4), binary)
    assert words[0] == 0x07230203, 'Invalid SPIR-V magic'
    i = 5
    while i < len(words):
        count, opcode = words[i] >> 16, words[i] & 0xffff
        assert count > 0, 'Invalid SPIR-V instruction'
        # OpExecutionMode, LocalSize (SPIR-V core enumerants).
        if opcode == 16 and words[i + 2] == 17:
            return tuple(words[i + 3:i + 6])
        i += count
    raise AssertionError('No literal LocalSize execution mode')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--glslc', required=True)
    args = parser.parse_args()
    root = Path(__file__).resolve().parents[1]
    cpp = root / 'phase1-skeleton/src/main/cpp'
    renderer = (cpp / 'vulkan_raw_pipeline.cpp').read_text()
    effect = renderer.split('if (activePipe != VK_NULL_HANDLE)', 1)[1]
    dispatch = re.search(
        r'vkCmdDispatch\(mReadbackCommandBuffer, \(ext.width \+ (\d+)u\) / (\d+)u, '
        r'\(ext.height \+ (\d+)u\) / (\d+)u, 1\)', effect)
    assert dispatch, 'Expected explicit effect dispatch dimensions'
    pad_x, size_x, pad_y, size_y = map(int, dispatch.groups())
    assert (pad_x, pad_y) == (size_x - 1, size_y - 1), 'Dispatch must round up'
    shaders = ['volumetric_relight', 'halide_particles', 'collodion_fluid',
               'wave_optics', 'cymatic_grain', 'muon_cloud']
    # Use the workspace: Windows sandbox temp paths may be invisible to glslc.
    with tempfile.TemporaryDirectory(prefix='camera-shader-check-', dir=root) as tmp:
        for name in shaders:
            src = cpp / 'shaders' / ('wave32_' + name + '.comp')
            out = Path(tmp) / (name + '.spv')
            subprocess.run([args.glslc, '-fshader-stage=compute', str(src), '-o', str(out)], check=True)
            actual = local_size(out.read_bytes())
            assert actual == (size_x, size_y, 1), (name, actual, 'dispatch mismatch')
            if name in ('halide_particles', 'wave_optics'):
                text = src.read_text()
                assert 'imageLoad(u_aces_inout' not in text, name + ': mutable source read'
                assert re.search(r'layout\(binding = 15\) uniform sampler2D u_aces_source', text)
            print(name + ': compiled, LocalSize matches host dispatch')
    dimensions = [(1, 1), (7, 3), (8, 4), (9, 5), (17, 19), (127, 65),
                  (4080, 3060), (4033, 3025)]
    for width, height in dimensions:
        nx, ny = (width + pad_x) // size_x, (height + pad_y) // size_y
        assert nx * size_x >= width and ny * size_y >= height
        assert (nx - 1) * size_x < width and (ny - 1) * size_y < height
        if width * height < 10000:
            visited = {(x, y) for y in range(ny * size_y) for x in range(nx * size_x)
                       if x < width and y < height}
            assert len(visited) == width * height
    print('PASS: 6 compiled shader contracts; 8 aligned/odd/tiny/full-size coverage cases.')
    print('Host diagnostics only: device rendering, synchronization validation, and image quality remain untested.')


if __name__ == '__main__':
    main()
