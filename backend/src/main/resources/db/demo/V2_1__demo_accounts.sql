-- DEMO DATA ONLY (the "demo" profile): sign-in for the six demo people.
-- Every demo account uses the password  DevFlow-demo-2026  (each with its own salt).
-- Never use the demo profile for real data: these passwords are public.
--
--   Daniel Okafor   admin    manages people and roles
--   Sofia Alvarez   manager  creates and edits projects, works in every project
--   Alex Rivera     member   works in the projects they're a member of
--   Priya Natarajan member
--   Marcus Chen     member
--   Hana Kim        viewer   read-only

UPDATE users SET role = 'admin',   password_hash = '{bcrypt}$2a$10$yn.rzirH664E6byI3Xi1IOEgJ.0ol9S6iakrn6e89h/EZPBiNzDjm' WHERE id = 'u-5';
UPDATE users SET role = 'manager', password_hash = '{bcrypt}$2a$10$wGkcp2iOZNRFCNzUa7bnEuQEhIX6RC6bSOQvpOmjsXAw3J6VLvhm2' WHERE id = 'u-4';
UPDATE users SET role = 'member',  password_hash = '{bcrypt}$2a$10$hJnbDtlKXyVoNta.6ZCh4u0ItNS3Mj5t..HEQUiqM7qxR4W.RxXqO' WHERE id = 'u-1';
UPDATE users SET role = 'member',  password_hash = '{bcrypt}$2a$10$mMTfQMz/OOvtvkVQprgJTuLoYois5v7GgkdSHQunaADVheh0iFifW' WHERE id = 'u-2';
UPDATE users SET role = 'member',  password_hash = '{bcrypt}$2a$10$PmW1pJ2DuYwF0kCxt87VOOESIWWeNob6dJTTqVLwNgsWc08T/8MaG' WHERE id = 'u-3';
UPDATE users SET role = 'viewer',  password_hash = '{bcrypt}$2a$10$Fabl2tivjGrkHOKaiw7Lw.DRZ4aaSwQ3wiUR4mKF6UrYykWaFZKfC' WHERE id = 'u-6';
