"""Family Link: family-sent guided tasks (skill id and status only)."""

from __future__ import annotations

import sqlalchemy as sa
from alembic import op

revision = "0009_family_tasks"
down_revision = "0008_family_link_profile"
branch_labels = None
depends_on = None


def upgrade() -> None:
    op.create_table(
        "family_tasks",
        sa.Column("task_id", sa.String(length=32), primary_key=True),
        sa.Column("household_id", sa.String(length=64), nullable=False),
        sa.Column("skill_id", sa.String(length=64), nullable=False),
        sa.Column("status", sa.String(length=12), nullable=False, server_default="sent"),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False),
        sa.Column("delivered_at", sa.DateTime(timezone=True), nullable=True),
        sa.Column("answered_at", sa.DateTime(timezone=True), nullable=True),
    )
    op.create_index(
        "idx_family_tasks_household_created", "family_tasks", ["household_id", "created_at"]
    )


def downgrade() -> None:
    op.drop_index("idx_family_tasks_household_created", table_name="family_tasks")
    op.drop_table("family_tasks")
