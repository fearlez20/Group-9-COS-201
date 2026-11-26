-- schema.sql - creates the MySQL database, the 3 tables and the sample data.
-- Run it once (instructions are in the README).

CREATE DATABASE IF NOT EXISTS campus_events;
USE campus_events;

-- Drop old tables first so you can re-run this file to reset the sample data.
DROP TABLE IF EXISTS rsvps;
DROP TABLE IF EXISTS events;
DROP TABLE IF EXISTS users;

CREATE TABLE users (
  id INT AUTO_INCREMENT PRIMARY KEY,
  name VARCHAR(100) NOT NULL,
  student_id VARCHAR(30) NOT NULL UNIQUE,
  email VARCHAR(120) NOT NULL UNIQUE,
  password VARCHAR(100) NOT NULL,
  role ENUM('student', 'admin') NOT NULL DEFAULT 'student'
);

CREATE TABLE events (
  id INT AUTO_INCREMENT PRIMARY KEY,
  title VARCHAR(150) NOT NULL,
  category VARCHAR(30) NOT NULL,
  event_date DATE NOT NULL,
  event_time TIME NOT NULL,
  location VARCHAR(150) NOT NULL,
  organizer VARCHAR(150) NOT NULL,
  description TEXT NOT NULL,
  max_attendees INT NULL
);

CREATE TABLE rsvps (
  id INT AUTO_INCREMENT PRIMARY KEY,
  event_id INT NOT NULL,
  user_id INT NOT NULL,
  status VARCHAR(20) NOT NULL DEFAULT 'confirmed',
  UNIQUE (event_id, user_id),   -- a student can RSVP to an event only once
  -- ON DELETE CASCADE: deleting an event or user automatically deletes their RSVPs
  FOREIGN KEY (event_id) REFERENCES events(id) ON DELETE CASCADE,
  FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
);

INSERT INTO users (id, name, student_id, email, password, role) VALUES
(1, 'Campus Admin', 'ADMIN001', 'admin@campus.edu', 'admin123', 'admin'),
(2, 'Favour Okoro', 'VU2026001', 'favour@example.com', 'password123', 'student'),
(3, 'Amina Bello', 'VU2026002', 'amina@example.com', 'password123', 'student'),
(4, 'Chidi Eze', 'VU2026003', 'chidi@example.com', 'password123', 'student'),
(5, 'Tola Adeyemi', 'VU2026004', 'tola@example.com', 'password123', 'student'),
(6, 'Zainab Musa', 'VU2026005', 'zainab@example.com', 'password123', 'student');

INSERT INTO events (id, title, category, event_date, event_time, location, organizer, description, max_attendees) VALUES
(1, 'Tech & Coding Workshop', 'Technology', '2026-10-11', '14:00', 'ICT Hall', 'Computer Science Society', 'A beginner-friendly workshop where you build your first web page and learn how code becomes a real website. Bring a laptop. Snacks provided.', 100),
(2, 'Career Fair 2026', 'Career', '2026-10-15', '10:00', 'Main Auditorium', 'Career Services Office', 'Meet recruiters from over 30 companies, drop off your CV and join short interview-practice sessions. Dress smart.', 500),
(3, 'Game Night', 'Entertainment', '2026-10-18', '18:00', 'Student Union Lounge', 'Gaming Club', 'Board games, FIFA tournament and card games. Come alone or with friends and win small prizes.', 60),
(4, 'Entrepreneurship Seminar', 'Career', '2026-10-22', '11:00', 'Business School Hall B', 'Enactus Chapter', 'Three young founders share how they started their businesses on campus and what they would do differently.', 150),
(5, 'Interfaculty Sports Day', 'Sports', '2026-10-25', '09:00', 'University Stadium', 'Sports Directorate', 'Football, relay races, volleyball and tug of war. Cheer for your faculty or join a team.', NULL),
(6, 'Mental Wellness Seminar', 'Academic', '2026-10-29', '15:00', 'Health Centre Hall', 'Counselling Unit', 'Practical tips for managing exam stress, sleep and workload, followed by an open Q&A with counsellors.', 80),
(7, 'Creative Arts Night', 'Entertainment', '2026-11-02', '19:00', 'Amphitheatre', 'Drama & Arts Club', 'An evening of poetry, live music, dance and short plays performed by students.', 200),
(8, 'Photography Workshop', 'Social', '2026-11-06', '13:00', 'Art Studio 2', 'Lens Society', 'Learn composition and lighting basics, then go on a guided photo walk around campus.', 30),
(9, 'Student Leadership Conference', 'Academic', '2026-11-12', '09:30', 'Senate Building', 'Student Affairs', 'A full day of talks and group sessions for current and aspiring student leaders.', 120),
(10, 'Developer Meetup', 'Technology', '2026-09-26', '16:00', 'ICT Hall', 'Developer Student Club', 'Monthly meetup with lightning talks and project demos. This is a past event, so it only shows when Upcoming only is switched off.', 70);

INSERT INTO rsvps (event_id, user_id, status) VALUES
(1, 2, 'confirmed'), (2, 2, 'confirmed'), (3, 2, 'confirmed'),
(1, 3, 'confirmed'), (2, 3, 'confirmed'), (5, 3, 'confirmed'),
(1, 4, 'confirmed'), (3, 4, 'confirmed'), (7, 4, 'confirmed'),
(2, 5, 'confirmed'), (4, 5, 'confirmed'),
(8, 6, 'confirmed'), (1, 6, 'confirmed'), (6, 6, 'confirmed');
