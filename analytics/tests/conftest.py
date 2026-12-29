"""Hypothesis profiles for the property tests (test_properties_*.py).

The pull-request lane and ``demo.py check`` run the ``pr`` profile, which caps every
property at a small example budget so the offline suite stays fast. The weekly lane
sets ``HYPOTHESIS_PROFILE=weekly`` for a much wider search. No deadline: a slow
Windows runner must not turn a correct property into a flaky one.
"""

import os

from hypothesis import HealthCheck, settings

settings.register_profile(
    "pr",
    max_examples=40,
    deadline=None,
    suppress_health_check=[HealthCheck.too_slow],
)
settings.register_profile(
    "weekly",
    max_examples=2000,
    deadline=None,
    suppress_health_check=[HealthCheck.too_slow],
)
settings.load_profile(os.environ.get("HYPOTHESIS_PROFILE", "pr"))
