"""users.data_delete_requested_at: mark DELETE /v1/me/data requests.

The endpoint only records the request (consent off + timestamp); actual
object/row deletion is handled later by the team. Existing users get NULL
(no deletion pending).
"""

from __future__ import annotations

import sqlalchemy as sa
from alembic import op

revision = "0003_data_delete_requested"
down_revision = "0002_voice_samples"
branch_labels = None
depends_on = None


def upgrade() -> None:
    op.add_column(
        "users",
        sa.Column(
            "data_delete_requested_at", sa.DateTime(timezone=True), nullable=True
        ),
    )


def downgrade() -> None:
    op.drop_column("users", "data_delete_requested_at")
