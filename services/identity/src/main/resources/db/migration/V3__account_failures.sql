-- A conta só bloqueia depois de 50 falhas; o endereço continua em 10.
ALTER TABLE login_attempt DROP CONSTRAINT login_attempt_max_failures;
ALTER TABLE login_attempt ADD CONSTRAINT login_attempt_max_failures CHECK (cardinality(failures) <= 50);
