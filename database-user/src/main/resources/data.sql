-- 全部为虚构数据，禁止用于生产或真实消息发送。
INSERT INTO app_user(id,password_hash,name,phone,enabled) VALUES
('u_demo_001','$2b$10$ssqwSbOtY3L9ue7/VvQDJ.TM3fI6vrWWbVYKTg4zVFRKHj0v6f/dW','王秀兰','13800000001',TRUE),
('u_demo_002','$2b$10$rTrSd/KUePeNITZMR3DrVO4EyN/15MdFIESpHpzIfMs.7VOO50qxK','周建安','13800000002',TRUE),
('u_demo_003','$2b$10$vuS2FYBa7AZ0FgmgGUR74ezVVvCpmqY5pYEbASLm7fAz5CRHy5LLG','赵静宁','13800000003',TRUE),
('u_demo_004','$2b$10$MqVrgnuD5ObNHZZxM4DSxuk7QRdjnWtdk119nwP0PNBRGyT75hxCi','停用样本','13800000004',FALSE);
INSERT INTO family_member(user_id,name,relation,phone,notify_allowed) VALUES
('u_demo_001','王晓晴','女儿','13900000011',TRUE),
('u_demo_001','王明远','儿子','13900000012',FALSE),
('u_demo_002','周小满','女儿','13900000021',TRUE);
INSERT INTO care_schedule(user_id,appointment_no,hospital_id,department_id,visit_date,visit_time,departure,accompany,remind,active) VALUES
('u_demo_001','MOCK-APT-001','H001','D004',CURRENT_DATE+2,'09:30','08:10',TRUE,TRUE,TRUE),
('u_demo_002','MOCK-APT-002','H001','D001',CURRENT_DATE+2,'09:30','08:20',FALSE,TRUE,TRUE),
('u_demo_001','MOCK-APT-003','H001','D004',CURRENT_DATE+3,'10:00','08:30',FALSE,FALSE,FALSE);
INSERT INTO care_material(schedule_id,item_name) VALUES (1,'就诊卡'),(1,'上次检查报告'),(2,'既往病历');
