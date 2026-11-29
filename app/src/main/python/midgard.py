"""Alias modul tingkat atas `import midgard` agar kompatibel dengan `midgard.load_dataset`."""

from midgard_kernel.datasets import list_datasets, load_dataset

__all__ = ["load_dataset", "list_datasets"]
