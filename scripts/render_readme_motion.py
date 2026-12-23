"""Compatibility entry point for the current README motion renderer."""
from render_readme_premium import make, hero, features_panel, features

if __name__ == "__main__":
    if not features.check("raqm"):
        raise RuntimeError("Persian text requires RAQM")
    make("noraproxy-motion.gif", hero())
    make("nora-product-motion.gif", features_panel())
