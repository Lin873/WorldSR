"""Run the bundled depth model for JniReplay or RgbdTest, without a phone."""
from argparse import ArgumentParser
from pathlib import Path

import numpy as np
from PIL import Image
from tflite_runtime.interpreter import Interpreter

parser = ArgumentParser()
parser.add_argument('source', type=Path)
parser.add_argument('output', type=Path)
parser.add_argument('--redwood', action='store_true')
args = parser.parse_args()
args.output.mkdir(exist_ok=True, parents=True)
engine = Interpreter(model_path='app/src/main/assets/midas.tflite', num_threads=2)
engine.allocate_tensors()
src, dst = engine.get_input_details()[0], engine.get_output_details()[0]
assert tuple(src['shape']) == (1, 256, 256, 3)
assert tuple(dst['shape']) == (1, 256, 256, 1)


def predict(image, name):
    # The two datasets are already upright. Follow the square sampling
    # in Detector.convert, then remove the bars as in DepthMap.prepare.
    h, w, _ = image.shape
    assert w >= h
    u = (np.arange(256, dtype=np.float32)+.5)/256
    x = (u*320).astype(int)*w//320
    y = ((.5+(u-.5)*(h/w))*320).astype(int)*w//320-(w-h)//2
    pixels = image[np.clip(y, 0, h-1)[:, None], x].astype(np.float32)
    engine.set_tensor(src['index'], ((pixels-115)/58)[None, ...])
    engine.invoke()
    prediction = engine.get_tensor(dst['index'])
    assert np.isfinite(prediction).all() and np.ptp(prediction) > 0
    prediction.astype('>f4').tofile(args.output/(name+'.bin'))


if args.redwood:
    for i in range(5):
        image = Image.open(args.source/f'color/{i:05}.jpg')
        predict(np.asarray(image.convert('RGB')), f'depth{i}')
else:
    for line in (args.source/'cam0/data.csv').read_text().splitlines()[1:821:5]:
        stamp = line.split(',')[0]
        image = Image.open(args.source/'cam0/data'/(stamp+'.png'))
        predict(np.asarray(image.convert('RGB')), stamp)
print('Prepared', len(list(args.output.glob('*.bin'))), 'inference frames')
