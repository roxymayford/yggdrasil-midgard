# Dataset Contoh Offline Midgard

Dataset CSV di direktori ini disalin otomatis ke folder kerja lokal kernel (`filesDir/midgard/data/`) sehingga dapat dimuat secara **100% offline** lewat `midgard.load_dataset("nama")`, `seaborn.load_dataset("nama")` (di-patch offline), maupun `pandas.read_csv("nama.csv")`.

## Sumber & Atribusi

Koleksi CSV diambil dari repositori `mwaskom/seaborn-data` (BSD-3-Clause):

1. **`iris.csv`** (`150` baris): Fisher (1936) / Anderson (1935) Iris flower dataset (Public Domain / UCI Machine Learning Repository).
2. **`tips.csv`** (`244` baris): Bryant & Smith (1995) Restaurant Tips dataset dari paket contoh `seaborn-data` / `reshape2` (MIT/BSD).
3. **`penguins.csv`** (`344` baris): Gorman, Williams & Fraser (2014) Palmer Archipelago Penguins dataset via `palmerpenguins` / `seaborn-data` (CC0 1.0 Public Domain).
