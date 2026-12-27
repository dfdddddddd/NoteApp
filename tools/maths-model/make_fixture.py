"""Makes the small network and its answers that SymbolModelTest compares the app's own code with.

    python make_fixture.py ../../core/src/jvmTest/resources/maths

Takes the module out of TRAINING_PROMPT.md, so that what is tested is what whoever trains was given.
Needs torch and numpy.
"""
import re, sys
from pathlib import Path

here, out = Path(__file__).parent, Path(sys.argv[1])
code = re.search(r"```python\n(.*?)```", (here / "TRAINING_PROMPT.md").read_text(), re.S).group(1)
kit = {}
exec(compile(code, "noteapp_symbols.py", "exec"), kit)
np, torch, nn = kit["np"], kit["torch"], kit["nn"]

rng = np.random.default_rng(7)
torch.manual_seed(7)
labels = [label for label in kit["CLASSES"] if kit["synthetic"](label, rng) is not None] + ["0", "x", "z", kit["JUNK"]]


def letter():
    t, which = np.linspace(0, 1, 20), rng.integers(3)
    if which == 0:
        return "0", [np.stack([50 * np.cos(6.3 * t), 60 * np.sin(6.3 * t)], 1)]
    if which == 1:
        return "x", [np.stack([100 * t, 90 * t], 1), np.stack([100 - 100 * t, 100 * t], 1)]
    return "z", [np.array([[0, 0], [80, 0], [0, 100], [80, 100.0]])]


def sample():
    chance = rng.random()
    if chance < .15:
        return kit["JUNK"], kit["junk"](letter, rng)
    label = labels[rng.integers(len(labels) - 1)]
    drawn = kit["synthetic"](label, rng)
    return (label, drawn) if drawn is not None else letter()


def batch(n):
    drawn = [sample() for _ in range(n)]
    made = [kit["features"](strokes if label == kit["JUNK"] else kit["augment"](label, strokes, rng)) for label, strokes in drawn]
    return torch.tensor(np.array([m[0] for m in made])), torch.tensor(np.array([m[1] for m in made])), torch.tensor([labels.index(d[0]) for d in drawn])


# The same network with fewer channels, or the file would be two megabytes.
net = kit["SymbolNet"](len(labels))
def conv(a, b):
    return nn.Sequential(nn.Conv2d(a, b, 3, padding=1, bias=False), nn.BatchNorm2d(b), nn.ReLU())
net.conv1, net.conv2, net.conv3, net.conv4, net.conv5 = conv(5, 6), conv(6, 8), conv(8, 8), conv(8, 12), conv(12, 12)
net.dense1, net.dense2 = nn.Linear(12 * 16 + 3, 24), nn.Linear(24, len(labels))
net.drop = nn.Dropout(0.1)
steps = 400
optimizer = torch.optim.AdamW(net.parameters(), 4e-3)
for step in range(steps):
    picture, extra, wanted = batch(128)
    net.train()
    loss = nn.functional.cross_entropy(net(picture, extra), wanted)
    optimizer.zero_grad(); loss.backward(); optimizer.step()
net.eval()
picture, extra, wanted = batch(1000)
print("right:", (net(picture, extra).argmax(1) == wanted).float().mean().item())
out.mkdir(parents=True, exist_ok=True)
kit["export"](net, labels, 1.3, "Made-up drawings only. For tests.", out / "tiny-symbols.safetensors")
odd = [("\\cdot", [[(5, 5)]]), ("-", [[(0, 3), (40, 3)]]), ("|", [[(3, 0), (3, 40)]]), ("0", [[(1, 1), (1, 1)], [(4, 9), (8, 9), (8, 9)]])]
kit["write_check"](net, labels, 1.3, [sample() for _ in range(40)] + odd, out / "tiny-symbols-check.json")
