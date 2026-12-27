# The network that recognises one handwritten maths sign

NoteApp reads handwritten maths in steps. All but one are rules in the app (`core/math/reading`): cutting ink into
lines, strokes into signs, and making an equation of signs by their size and place. The one step that has to be
learned is telling **which sign** a few strokes are. The one in the app was trained in December 2026: see [`REPORT.md`](REPORT.md).

| File | What it is for |
|---|---|
| [`TRAINING_PROMPT.md`](TRAINING_PROMPT.md) | Give this whole file to whoever trains the network, an AI or a person. It holds the data that may be used, the code that has to be the same on both sides, the training, the checks and the report |
| `make_fixture.py` | Takes the code out of the prompt and makes the tiny network that the app's tests compare themselves with. Only needed after a change to the prompt's code |

## When a new network comes back

It should come with `symbols.safetensors`, `symbols-check.json`, `REPORT.md` and `ATTRIBUTION.md`. Put them somewhere outside
the repository, and try it:

```bash
./gradlew -q :core:mathReport -Pmodel=/path/symbols.safetensors -Pcheck=/path/symbols-check.json -Psamples=/path/NoteApp-maths-samples.json
```

It says whether the app computes the same as the training did, and how much of the samples is read right: for each level, fully
right, right within the first three readings, and the share of signs that are right. The samples come out of the app at
Settings ▸ Handwriting ▸ *Handwritten maths samples*. `-Pcheck` and `-Psamples` may be left out.

Read `ATTRIBUTION.md` before it goes into the app: every dataset has to allow commercial use.
