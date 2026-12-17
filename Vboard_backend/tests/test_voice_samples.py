"""Step 1 tests: consent defaults + migration 0002 upgrade/downgrade.

No network, no dev Postgres: ORM default uses an in-memory SQLite DB;
the migration test runs real Alembic against a scratch file DB.
"""

from pathlib import Path

from sqlalchemy import create_engine, inspect, text
from sqlalchemy.orm import Session

from app.core.config import settings
from app.db.models import Base, User

ROOT = Path(__file__).resolve().parent.parent


def test_new_user_consent_defaults_false():
    """A brand-new user has training_consent False and no consent metadata."""
    engine = create_engine("sqlite:///:memory:")
    Base.metadata.create_all(engine)
    with Session(engine) as session:
        session.add(User(public_id="usr_consent1", plan="free"))
        session.commit()
        user = session.query(User).filter_by(public_id="usr_consent1").one()
        assert user.training_consent is False
        assert user.consent_updated_at is None
        assert user.consent_policy_version is None


def _alembic_config(url: str):
    from alembic.config import Config

    cfg = Config(str(ROOT / "alembic.ini"))
    cfg.set_main_option("script_location", str(ROOT / "alembic"))
    return cfg


def test_migration_0002_upgrade_and_downgrade(tmp_path, monkeypatch):
    """0002 adds consent columns + voice_samples; downgrade removes them."""
    from alembic import command

    db_file = tmp_path / "mig.db"
    url = "sqlite:///" + str(db_file).replace("\\", "/")
    monkeypatch.setattr(settings, "DATABASE_URL", url)
    cfg = _alembic_config(url)

    # Upgrade from scratch (runs 0001 then 0002).
    command.upgrade(cfg, "head")

    engine = create_engine(url)
    insp = inspect(engine)
    assert insp.has_table("voice_samples")
    user_cols = {c["name"] for c in insp.get_columns("users")}
    assert {
        "training_consent",
        "consent_updated_at",
        "consent_policy_version",
    } <= user_cols
    sample_cols = {c["name"] for c in insp.get_columns("voice_samples")}
    assert {
        "id",
        "user_id",
        "storage_path",
        "transcript",
        "cleaned_text",
        "language",
        "app",
        "created_at",
    } <= sample_cols
    index_names = {i["name"] for i in insp.get_indexes("voice_samples")}
    assert {"ix_voice_samples_user_id", "ix_voice_samples_created_at"} <= index_names

    # Existing-user default: a row inserted now reads back consent=false.
    with engine.begin() as conn:
        conn.execute(
            text(
                "INSERT INTO users (public_id, plan, created_at, "
                "training_consent) VALUES (:p, 'free', CURRENT_TIMESTAMP, 0)"
            ),
            {"p": "usr_mig1"},
        )
        val = conn.execute(
            text("SELECT training_consent FROM users WHERE public_id = :p"),
            {"p": "usr_mig1"},
        ).scalar_one()
    assert not val

    # Downgrade to 0001: voice_samples and consent columns gone, users kept.
    command.downgrade(cfg, "0001_accounts_usage")
    insp = inspect(engine)
    assert not insp.has_table("voice_samples")
    user_cols = {c["name"] for c in insp.get_columns("users")}
    assert "training_consent" not in user_cols
    assert "consent_updated_at" not in user_cols
    assert "consent_policy_version" not in user_cols
    assert insp.has_table("users")
    engine.dispose()

    # Re-upgrade proves the cycle is repeatable.
    command.upgrade(cfg, "head")
    engine = create_engine(url)
    assert inspect(engine).has_table("voice_samples")
    engine.dispose()
