"""Anomaly detection service for MachinaGuard.

Deliberately separate from the Spring Boot backend. The reasoning is recorded
in docs/adr/0002-separate-ml-service.md: the Python scientific stack has no
credible JVM equivalent, and a model that needs retraining should not force a
redeploy of the API that serves authentication.
"""

__version__ = "0.1.0"
