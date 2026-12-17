"""Opt-in voice samples: consent columns on users + voice_samples table.

Existing users get training_consent=false (server default) — sample saving
stays off until a user explicitly opts in.
"""

from __future__ import annotations

import sqlalchemy as sa

from alembic import op

revision = "0002_voice_samples"
down_revision = "0001_accounts_usage"
branch_labels = None
depends_on = None


def upgrade() -> None:
    op.add_column(
        "users",
        sa.Column(
            "training_consent",
            sa.Boolean(),
            nullable=False,
            server_default=sa.false(),
        ),
    )
    op.add_column(
        "users",
        sa.Column("consent_updated_at", sa.DateTime(timezone=True), nullable=True),
    )
    op.add_column(
        "users",
        sa.Column("consent_policy_version", sa.String(32), nullable=True),
    )
    op.create_table(
        "voice_samples",
        sa.Column("id", sa.Integer(), primary_key=True, autoincrement=True),
        sa.Column(
            "user_id",
            sa.Integer(),
            sa.ForeignKey("users.id", ondelete="CASCADE"),
            nullable=False,
        ),
        sa.Column("storage_path", sa.String(512), unique=True, nullable=False),
        sa.Column("transcript", sa.Text(), nullable=False),
        sa.Column("cleaned_text", sa.Text(), nullable=True),
        sa.Column("language", sa.String(64), nullable=True),
        sa.Column("app", sa.String(64), nullable=True),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False),
    )
    op.create_index("ix_voice_samples_user_id", "voice_samples", ["user_id"])
    op.create_index("ix_voice_samples_created_at", "voice_samples", ["created_at"])


def downgrade() -> None:
    op.drop_index("ix_voice_samples_created_at", table_name="voice_samples")
    op.drop_index("ix_voice_samples_user_id", table_name="voice_samples")
    op.drop_table("voice_samples")
    op.drop_column("users", "consent_policy_version")
    op.drop_column("users", "consent_updated_at")
    op.drop_column("users", "training_consent")
