\getenv user_db_role USER_DB_USER
\getenv user_db_password USER_DB_PASSWORD

SELECT format('CREATE ROLE %I LOGIN PASSWORD %L', :'user_db_role', :'user_db_password')
WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = :'user_db_role') \gexec

SELECT format('CREATE DATABASE users OWNER %I', :'user_db_role')
WHERE NOT EXISTS (SELECT FROM pg_database WHERE datname = 'users') \gexec

REVOKE CONNECT ON DATABASE users FROM PUBLIC;
