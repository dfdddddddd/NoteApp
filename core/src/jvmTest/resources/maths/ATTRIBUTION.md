# Data used to train `symbols.safetensors`

Licences were read on the datasets' own pages on 26 December 2026. No other data and no pretrained weights were used.

| | HWRT | Detexify | UJI Pen Characters 2 |
|---|---|---|---|
| Name | HWRT database of handwritten symbols (2015-01-28) | detexify-data (dump `detexify.sql.gz`, 2016-09-17) | UJI Pen Characters (Version 2) |
| Authors | Martin Thoma; about 90 % made available by Daniel Kirsch (Detexify) | Daniel Kirsch and the users of Detexify | F. Prat, M. J. Castro, D. Llorens, A. Marzal, J. M. Vilar |
| From | https://zenodo.org/records/50022, doi 10.5281/zenodo.50022, md5 `2bf1d089ce65c0a39e57064516f1bd1c` | https://github.com/kirel/detexify-data, the Google Drive folder linked in its README | https://archive.ics.uci.edu/dataset/177, doi 10.24432/C5FG8S |
| Licence | Open Database License (ODbL) 1.0, https://opendatacommons.org/licenses/odbl/1-0/ | Open Database License (ODbL) 1.0 | Creative Commons Attribution 4.0 (CC BY 4.0), https://creativecommons.org/licenses/by/4.0/ |
| Used | samples whose sign is one of the app's classes | only to fill classes with fewer than 1000 samples | samples whose sign is one of the app's classes |

**Changes to all three:** only the x and y of the pen points were kept (no times, no browser names); LaTeX names, Detexify
keys and characters were mapped to the app's labels; duplicate drawings were removed; the samples were split into
training, validation and test parts; for training they were varied at random (turned, sheared, stretched, bent), and
pairs were combined into "junk" samples; up to 3 % of the training samples of a class were dropped as wrongly labelled.
`prepare_data.py` and `train.py` do all of this from the original downloads.

The samples of `=` are made up by `synthetic()` in `noteapp_symbols.py` and are nobody else's.

`symbols-check.json` contains drawings from the three datasets (150 signs of the test part) and so is itself an extract of them:
the notices above belong with it wherever it is passed on.

## Notice for the app

> Handwriting recognition trained on the HWRT database of handwritten symbols (Martin Thoma) and detexify-data (Daniel
> Kirsch), both available under the Open Database License (ODbL) 1.0, and on UJI Pen Characters version 2 (F. Prat,
> M. J. Castro, D. Llorens, A. Marzal, J. M. Vilar), CC BY 4.0. The data was modified.

The ODbL asks for a notice when something produced from the database is used publicly, and for sharing alike when an
adapted *database* is passed on. Whether trained weights are the one or the other is not settled; this file is not legal advice.
