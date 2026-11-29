"""Probe ringan M1 untuk memverifikasi versi CPython dan 6 library inti secara offline."""

import json
import platform


def collect_runtime_info():
    """Mengumpulkan versi Python dan 6 paket inti serta melakukan smoke check offline."""
    packages = {}
    errors = []

    try:
        import numpy as np
        packages["numpy"] = getattr(np, "__version__", "unknown")
    except Exception as exc:
        packages["numpy"] = "ERROR"
        errors.append(f"numpy: {type(exc).__name__}: {exc}")

    try:
        import pandas as pd
        packages["pandas"] = getattr(pd, "__version__", "unknown")
    except Exception as exc:
        packages["pandas"] = "ERROR"
        errors.append(f"pandas: {type(exc).__name__}: {exc}")

    try:
        import scipy
        packages["scipy"] = getattr(scipy, "__version__", "unknown")
    except Exception as exc:
        packages["scipy"] = "ERROR"
        errors.append(f"scipy: {type(exc).__name__}: {exc}")

    try:
        import sklearn
        packages["scikit-learn"] = getattr(sklearn, "__version__", "unknown")
    except Exception as exc:
        packages["scikit-learn"] = "ERROR"
        errors.append(f"scikit-learn: {type(exc).__name__}: {exc}")

    try:
        import matplotlib
        matplotlib.use("Agg")
        packages["matplotlib"] = getattr(matplotlib, "__version__", "unknown")
    except Exception as exc:
        packages["matplotlib"] = "ERROR"
        errors.append(f"matplotlib: {type(exc).__name__}: {exc}")

    try:
        import seaborn as sns
        packages["seaborn"] = getattr(sns, "__version__", "unknown")
    except Exception as exc:
        packages["seaborn"] = "ERROR"
        errors.append(f"seaborn: {type(exc).__name__}: {exc}")

    smoke_ok = False
    if not errors:
        try:
            import numpy as np
            import pandas as pd
            from sklearn.metrics import accuracy_score

            arr = np.array([1, 0, 1, 1])
            frame = pd.DataFrame({"y": arr})
            acc = accuracy_score(frame["y"], [1, 0, 1, 1])
            smoke_ok = abs(float(acc) - 1.0) < 1e-9
            if not smoke_ok:
                errors.append(f"smoke: unexpected accuracy_score={acc}")
        except Exception as exc:
            errors.append(f"smoke: {type(exc).__name__}: {exc}")

    payload = {
        "python_version": platform.python_version(),
        "python_implementation": platform.python_implementation(),
        "machine": platform.machine(),
        "packages": packages,
        "ok": smoke_ok and not errors,
        "error_message": "\n".join(errors) if errors else None,
    }
    return json.dumps(payload, ensure_ascii=False)
