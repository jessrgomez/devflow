-- Demo: project roles for the demo people, from their job titles, in every project they're on.
-- (Real data starts without project roles; they're set in each project's Members & roles.)

UPDATE project_members pm
JOIN users u ON u.id = pm.user_id
SET pm.project_role = CASE u.title
    WHEN 'Product Manager' THEN 'project_manager'
    WHEN 'Tech Lead' THEN 'tech_lead'
    WHEN 'Frontend Developer' THEN 'frontend_developer'
    WHEN 'Backend Developer' THEN 'backend_developer'
    WHEN 'UI/UX Designer' THEN 'ui_ux_designer'
    WHEN 'QA Engineer' THEN 'qa_engineer'
  END
WHERE u.id IN ('u-1', 'u-2', 'u-3', 'u-4', 'u-5', 'u-6');
