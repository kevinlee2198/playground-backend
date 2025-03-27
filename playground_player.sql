-- MySQL dump 10.13  Distrib 8.0.36, for Linux (x86_64)
--
-- Host: playground-db.cnkok88uqra4.us-east-2.rds.amazonaws.com    Database: playground
-- ------------------------------------------------------
-- Server version	8.0.36

/*!40101 SET @OLD_CHARACTER_SET_CLIENT=@@CHARACTER_SET_CLIENT */;
/*!40101 SET @OLD_CHARACTER_SET_RESULTS=@@CHARACTER_SET_RESULTS */;
/*!40101 SET @OLD_COLLATION_CONNECTION=@@COLLATION_CONNECTION */;
/*!50503 SET NAMES utf8mb4 */;
/*!40103 SET @OLD_TIME_ZONE=@@TIME_ZONE */;
/*!40103 SET TIME_ZONE='+00:00' */;
/*!40014 SET @OLD_UNIQUE_CHECKS=@@UNIQUE_CHECKS, UNIQUE_CHECKS=0 */;
/*!40014 SET @OLD_FOREIGN_KEY_CHECKS=@@FOREIGN_KEY_CHECKS, FOREIGN_KEY_CHECKS=0 */;
/*!40101 SET @OLD_SQL_MODE=@@SQL_MODE, SQL_MODE='NO_AUTO_VALUE_ON_ZERO' */;
/*!40111 SET @OLD_SQL_NOTES=@@SQL_NOTES, SQL_NOTES=0 */;
SET @MYSQLDUMP_TEMP_LOG_BIN = @@SESSION.SQL_LOG_BIN;
SET @@SESSION.SQL_LOG_BIN= 0;

--
-- GTID state at the beginning of the backup 
--

SET @@GLOBAL.GTID_PURGED=/*!80000 '+'*/ '';

--
-- Table structure for table `basketball_box_score`
--

DROP TABLE IF EXISTS `basketball_box_score`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `basketball_box_score` (
  `assists` int DEFAULT NULL,
  `blocks` int DEFAULT NULL,
  `defensive_rebounds` int DEFAULT NULL,
  `field_goal_percentage` float DEFAULT NULL,
  `field_goals_attempted` int DEFAULT NULL,
  `field_goals_made` int DEFAULT NULL,
  `free_throw_percentage` float DEFAULT NULL,
  `free_throws_attempted` int DEFAULT NULL,
  `free_throws_made` int DEFAULT NULL,
  `offensive_rebounds` int DEFAULT NULL,
  `personal_fouls` int DEFAULT NULL,
  `points` int DEFAULT NULL,
  `steals` int DEFAULT NULL,
  `three_pointers_attempted` int DEFAULT NULL,
  `three_pointers_made` int DEFAULT NULL,
  `three_pointers_percentage` float DEFAULT NULL,
  `total_rebounds` int DEFAULT NULL,
  `turnovers` int DEFAULT NULL,
  `two_pointer_percentage` float DEFAULT NULL,
  `two_pointers_attempted` int DEFAULT NULL,
  `two_pointers_made` int DEFAULT NULL,
  `game_id` bigint NOT NULL,
  `player_id` bigint NOT NULL,
  `created_date` datetime(6) NOT NULL,
  `modified_date` datetime(6) NOT NULL,
  `created_by` varchar(255) NOT NULL,
  `modified_by` varchar(255) DEFAULT NULL,
  PRIMARY KEY (`game_id`,`player_id`),
  KEY `player_id` (`player_id`),
  CONSTRAINT `basketball_box_score_ibfk_2` FOREIGN KEY (`player_id`) REFERENCES `player` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `basketball_box_score`
--

LOCK TABLES `basketball_box_score` WRITE;
/*!40000 ALTER TABLE `basketball_box_score` DISABLE KEYS */;
INSERT INTO `basketball_box_score` VALUES (NULL,2,8,0.238095,21,5,NULL,NULL,NULL,NULL,NULL,12,1,11,2,0.181818,8,NULL,0.3,10,3,2,2,'2024-03-19 04:58:11.793861','2024-03-19 04:58:11.793861','amudhan1998@gmail.com','amudhan1998@gmail.com'),(NULL,NULL,11,0.272727,22,6,NULL,NULL,NULL,NULL,NULL,16,NULL,11,4,0.363636,11,1,0.181818,11,2,2,3,'2024-03-19 05:04:06.940053','2024-03-19 05:04:06.940053','amudhan1998@gmail.com','amudhan1998@gmail.com'),(NULL,NULL,7,0.368421,19,7,NULL,NULL,NULL,NULL,NULL,19,NULL,16,5,0.3125,7,NULL,0.666667,3,2,33,2,'2024-04-01 04:52:34.086120','2024-04-01 04:52:34.086120','amudhan1998@gmail.com','amudhan1998@gmail.com'),(NULL,NULL,4,0.142857,14,2,NULL,NULL,NULL,3,NULL,5,NULL,7,1,0.142857,7,NULL,0.142857,7,1,33,3,'2024-04-01 04:57:37.857234','2024-04-01 04:57:37.857234','amudhan1998@gmail.com','amudhan1998@gmail.com'),(NULL,1,4,0.3,20,6,NULL,NULL,NULL,NULL,NULL,16,NULL,16,4,0.25,4,NULL,0.5,4,2,35,2,'2024-04-10 01:28:02.274636','2024-04-10 01:28:02.274636','amudhan1998@gmail.com','amudhan1998@gmail.com'),(NULL,NULL,5,0.26087,23,6,NULL,NULL,NULL,4,1,14,NULL,14,2,0.142857,9,NULL,0.444444,9,4,35,3,'2024-04-10 01:36:40.262490','2024-04-10 01:36:40.262490','amudhan1998@gmail.com','amudhan1998@gmail.com'),(2,NULL,6,0.25,16,4,NULL,NULL,NULL,2,NULL,9,NULL,4,1,0.25,8,NULL,0.25,12,3,45,2,'2024-04-20 05:05:39.235452','2024-04-20 05:05:39.235452','amudhan1998@gmail.com','amudhan1998@gmail.com'),(1,NULL,3,0.5,6,3,NULL,NULL,NULL,1,NULL,7,NULL,2,1,0.5,4,NULL,0.5,4,2,45,3,'2024-04-20 05:15:05.727394','2024-04-20 05:15:05.727394','amudhan1998@gmail.com','amudhan1998@gmail.com'),(1,NULL,8,0.285714,14,4,NULL,NULL,NULL,1,NULL,8,2,2,0,0,9,3,0.333333,12,4,45,7,'2024-04-20 05:25:13.847688','2024-04-20 05:25:13.847688','amudhan1998@gmail.com','amudhan1998@gmail.com'),(1,1,14,0.214286,28,6,NULL,NULL,NULL,6,NULL,16,2,13,4,0.307692,20,2,0.133333,15,2,45,8,'2024-04-20 05:36:28.317470','2024-04-20 05:36:28.317470','amudhan1998@gmail.com','amudhan1998@gmail.com'),(NULL,NULL,15,0.142857,28,4,NULL,NULL,NULL,1,NULL,9,NULL,19,1,0.0526316,16,NULL,0.333333,9,3,181,2,'2024-05-16 01:49:11.810894','2024-05-16 03:37:22.264279','amudhan1998@gmail.com','amudhan1998@gmail.com'),(NULL,NULL,13,0.333333,36,12,NULL,NULL,NULL,2,NULL,29,NULL,20,5,0.25,15,NULL,0.4375,16,7,181,19,'2024-05-16 01:49:11.795002','2024-05-16 03:47:00.635022','amudhan1998@gmail.com','amudhan1998@gmail.com'),(3,2,6,0.272727,11,3,NULL,NULL,NULL,1,NULL,7,NULL,5,1,0.2,7,NULL,0.333333,6,2,223,2,'2024-05-27 03:18:06.867694','2024-05-27 04:56:33.261377','amudhan1998@gmail.com','katherinesocool1998@gmail.com'),(NULL,1,3,0.318182,22,7,NULL,NULL,NULL,1,NULL,14,2,1,NULL,NULL,4,NULL,0.333333,21,7,223,21,'2024-05-27 03:18:06.855833','2024-05-27 04:37:00.068349','amudhan1998@gmail.com','katherinesocool1998@gmail.com'),(1,4,9,0.421053,19,8,NULL,NULL,NULL,4,NULL,18,NULL,7,2,0.285714,13,2,0.5,12,6,223,22,'2024-05-27 03:18:06.857168','2024-05-27 04:47:50.081266','amudhan1998@gmail.com','katherinesocool1998@gmail.com'),(2,NULL,5,NULL,4,NULL,NULL,NULL,NULL,2,NULL,NULL,NULL,NULL,NULL,NULL,7,NULL,NULL,4,NULL,223,24,'2024-05-27 03:18:06.866433','2024-05-27 04:23:14.853711','amudhan1998@gmail.com','katherinesocool1998@gmail.com'),(1,NULL,3,0.555556,9,5,NULL,NULL,NULL,NULL,NULL,12,1,5,2,0.4,3,NULL,0.75,4,3,224,2,'2024-05-27 03:39:29.815341','2024-05-27 08:43:59.632116','amudhan1998@gmail.com','katherinesocool1998@gmail.com'),(3,1,4,0.5,10,5,NULL,NULL,NULL,1,NULL,10,NULL,NULL,NULL,NULL,5,NULL,0.5,10,5,224,21,'2024-05-27 03:39:29.813545','2024-05-27 05:42:01.445933','amudhan1998@gmail.com','katherinesocool1998@gmail.com'),(NULL,NULL,5,0.222222,18,4,NULL,NULL,NULL,2,NULL,11,NULL,16,3,0.1875,7,NULL,0.5,2,1,224,22,'2024-05-27 03:39:29.809665','2024-05-27 05:42:50.132904','amudhan1998@gmail.com','katherinesocool1998@gmail.com'),(NULL,NULL,1,NULL,2,NULL,NULL,NULL,NULL,5,NULL,NULL,NULL,1,NULL,NULL,6,1,NULL,1,NULL,224,24,'2024-05-27 03:39:29.806044','2024-05-27 05:43:47.104289','amudhan1998@gmail.com','katherinesocool1998@gmail.com'),(3,2,4,NULL,NULL,NULL,NULL,NULL,NULL,3,NULL,NULL,0,NULL,NULL,NULL,7,NULL,NULL,NULL,NULL,319,2,'2024-06-21 00:39:03.731523','2024-06-21 03:41:28.686965','amudhan1998@gmail.com','katherinesocool1998@gmail.com'),(1,NULL,3,0.25,4,1,NULL,NULL,NULL,1,NULL,2,NULL,NULL,NULL,NULL,4,1,0.25,4,1,319,3,'2024-06-21 00:39:03.730364','2024-06-21 03:43:58.827996','amudhan1998@gmail.com','katherinesocool1998@gmail.com'),(1,NULL,3,0.4,15,6,NULL,NULL,NULL,NULL,NULL,12,1,3,0,0,3,1,0.5,12,6,319,7,'2024-06-21 00:39:03.725234','2024-06-21 03:40:14.974965','amudhan1998@gmail.com','katherinesocool1998@gmail.com'),(2,NULL,6,0.272727,11,3,NULL,NULL,NULL,1,NULL,7,1,5,1,0.2,7,NULL,0.333333,6,2,319,8,'2024-06-21 00:39:03.732755','2024-06-21 03:46:01.817446','amudhan1998@gmail.com','katherinesocool1998@gmail.com'),(NULL,NULL,NULL,0.375,8,3,NULL,NULL,NULL,NULL,NULL,7,NULL,2,1,0.5,NULL,NULL,0.333333,6,2,319,21,'2024-06-21 00:39:03.727745','2024-06-21 03:44:54.371048','amudhan1998@gmail.com','katherinesocool1998@gmail.com'),(2,1,3,0.210526,19,4,NULL,NULL,NULL,3,NULL,10,1,13,2,0.153846,6,NULL,0.333333,6,2,319,22,'2024-06-21 00:39:03.729109','2024-06-21 05:48:09.724230','amudhan1998@gmail.com','katherinesocool1998@gmail.com'),(NULL,NULL,NULL,0.461538,13,6,NULL,NULL,NULL,NULL,NULL,17,NULL,9,5,0.555556,NULL,NULL,0.25,4,1,328,2,'2024-08-29 22:19:42.427882','2024-08-30 03:29:35.412201','amudhan1998@gmail.com','amudhan1998@gmail.com'),(NULL,NULL,NULL,0.357143,14,5,NULL,NULL,NULL,NULL,NULL,14,NULL,10,4,0.4,NULL,NULL,0.25,4,1,328,8,'2024-08-29 22:19:42.419883','2024-08-30 03:25:41.438468','amudhan1998@gmail.com','amudhan1998@gmail.com'),(NULL,NULL,8,0.4,15,6,NULL,NULL,NULL,NULL,NULL,15,NULL,9,3,0.333333,8,1,0.5,6,3,329,2,'2024-08-29 23:55:21.049968','2024-08-30 03:58:54.300371','amudhan1998@gmail.com','amudhan1998@gmail.com'),(NULL,NULL,5,0.238095,21,5,NULL,NULL,NULL,8,NULL,11,NULL,9,1,0.111111,13,NULL,0.333333,12,4,329,3,'2024-08-29 23:55:21.044830','2024-08-30 03:57:37.179406','amudhan1998@gmail.com','amudhan1998@gmail.com'),(1,NULL,3,NULL,3,NULL,NULL,NULL,NULL,NULL,NULL,NULL,1,3,NULL,NULL,3,NULL,NULL,NULL,NULL,340,2,'2024-11-04 05:55:19.846344','2024-11-04 06:05:36.134589','amudhan1998@gmail.com','amudhan1998@gmail.com'),(NULL,NULL,NULL,NULL,2,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL,1,NULL,2,NULL,340,3,'2024-11-04 05:55:19.850182','2024-11-04 06:06:07.913056','amudhan1998@gmail.com','amudhan1998@gmail.com'),(NULL,1,2,0.2,5,1,NULL,NULL,NULL,NULL,NULL,2,NULL,NULL,NULL,NULL,2,1,0.2,5,1,340,7,'2024-11-04 05:55:19.847685','2024-11-04 06:07:00.229177','amudhan1998@gmail.com','amudhan1998@gmail.com'),(NULL,NULL,NULL,0.333333,3,1,NULL,NULL,NULL,NULL,NULL,2,NULL,NULL,NULL,NULL,NULL,NULL,0.333333,3,1,340,10,'2024-11-04 05:55:19.840775','2024-11-04 06:08:16.038229','amudhan1998@gmail.com','amudhan1998@gmail.com'),(1,NULL,8,0.5,10,5,NULL,NULL,NULL,1,NULL,13,2,6,3,0.5,9,NULL,0.5,4,2,340,22,'2024-11-04 05:55:19.843170','2024-11-04 06:07:40.892775','amudhan1998@gmail.com','amudhan1998@gmail.com'),(2,NULL,3,0.375,8,3,NULL,NULL,NULL,NULL,NULL,7,NULL,2,1,0.5,3,1,0.333333,6,2,340,99,'2024-11-04 05:55:19.844809','2024-11-04 06:08:50.736311','amudhan1998@gmail.com','amudhan1998@gmail.com'),(NULL,3,2,0.166667,6,1,NULL,NULL,NULL,2,NULL,2,1,3,NULL,NULL,4,NULL,0.333333,3,1,341,2,'2024-11-04 07:47:17.453141','2024-11-04 07:49:18.617338','amudhan1998@gmail.com','amudhan1998@gmail.com'),(NULL,NULL,1,NULL,3,NULL,NULL,NULL,NULL,1,NULL,NULL,1,2,NULL,NULL,2,NULL,NULL,1,NULL,341,3,'2024-11-04 07:47:17.447122','2024-11-04 07:49:44.864071','amudhan1998@gmail.com','amudhan1998@gmail.com'),(NULL,NULL,5,0.181818,11,2,NULL,NULL,NULL,2,NULL,5,NULL,4,1,0.25,7,1,0.142857,7,1,341,7,'2024-11-04 07:47:17.460486','2024-11-04 07:50:19.676039','amudhan1998@gmail.com','amudhan1998@gmail.com'),(2,NULL,NULL,0.142857,7,1,NULL,NULL,NULL,3,NULL,2,NULL,NULL,NULL,NULL,3,NULL,0.142857,7,1,341,10,'2024-11-04 07:47:17.450569','2024-11-04 07:51:44.487414','amudhan1998@gmail.com','amudhan1998@gmail.com'),(NULL,NULL,7,0.4,15,6,NULL,NULL,NULL,5,NULL,16,NULL,10,4,0.4,12,NULL,0.4,5,2,341,22,'2024-11-04 07:47:17.467140','2024-11-04 07:51:04.656561','amudhan1998@gmail.com','amudhan1998@gmail.com'),(NULL,NULL,2,0.166667,12,2,NULL,NULL,NULL,3,NULL,4,1,4,NULL,NULL,5,1,0.25,8,2,341,99,'2024-11-04 07:47:17.431113','2024-11-04 07:52:53.812203','amudhan1998@gmail.com','amudhan1998@gmail.com'),(2,2,4,0.25,4,1,NULL,NULL,NULL,1,NULL,3,NULL,1,1,1,5,NULL,NULL,3,NULL,342,2,'2024-11-04 08:10:17.495595','2024-11-04 08:12:10.068078','amudhan1998@gmail.com','amudhan1998@gmail.com'),(1,NULL,2,0.6,5,3,NULL,NULL,NULL,1,NULL,7,NULL,3,1,0.333333,3,NULL,1,2,2,342,3,'2024-11-04 08:10:17.515614','2024-11-04 08:12:51.938623','amudhan1998@gmail.com','amudhan1998@gmail.com'),(2,NULL,3,0.545455,11,6,NULL,NULL,NULL,1,NULL,13,2,5,1,0.2,4,3,0.833333,6,5,342,7,'2024-11-04 08:10:17.489848','2024-11-04 08:22:00.177563','amudhan1998@gmail.com','amudhan1998@gmail.com'),(1,NULL,2,0.25,4,1,NULL,NULL,NULL,1,NULL,2,NULL,NULL,NULL,NULL,3,1,0.25,4,1,342,10,'2024-11-04 08:10:17.511016','2024-11-04 08:15:25.981603','amudhan1998@gmail.com','amudhan1998@gmail.com'),(3,1,4,0.125,8,1,NULL,NULL,NULL,2,NULL,3,3,5,1,0.2,6,NULL,NULL,3,NULL,342,22,'2024-11-04 08:10:17.508279','2024-11-04 08:14:34.178723','amudhan1998@gmail.com','amudhan1998@gmail.com'),(NULL,NULL,2,0.428571,7,3,NULL,NULL,NULL,1,NULL,8,NULL,6,2,0.333333,3,1,1,1,1,342,99,'2024-11-04 08:10:17.505900','2024-11-04 08:16:13.555201','amudhan1998@gmail.com','amudhan1998@gmail.com'),(2,2,14,0.153846,13,2,NULL,NULL,NULL,3,NULL,6,2,8,2,0.25,17,2,NULL,5,NULL,343,2,'2024-11-06 00:44:36.607716','2024-11-07 08:36:20.482848','amudhan1998@gmail.com','amudhan1998@gmail.com'),(NULL,NULL,NULL,0.333333,6,2,NULL,NULL,NULL,NULL,NULL,4,1,2,NULL,NULL,NULL,NULL,0.5,4,2,343,3,'2024-11-07 08:37:04.039586','2024-11-07 08:37:04.039586','amudhan1998@gmail.com','amudhan1998@gmail.com'),(5,NULL,2,0.285714,14,4,NULL,NULL,NULL,2,NULL,10,NULL,4,2,0.5,4,1,0.2,10,2,343,7,'2024-11-07 08:38:49.373456','2024-11-07 08:38:49.373456','amudhan1998@gmail.com','amudhan1998@gmail.com'),(2,NULL,3,NULL,6,NULL,NULL,NULL,NULL,NULL,NULL,NULL,1,6,NULL,NULL,3,1,NULL,NULL,NULL,343,10,'2024-11-07 08:40:06.647916','2024-11-07 20:20:29.965010','amudhan1998@gmail.com','amudhan1998@gmail.com'),(1,2,8,0.318182,22,7,NULL,NULL,NULL,4,NULL,17,1,9,3,0.333333,12,NULL,0.307692,13,4,343,22,'2024-11-07 08:39:37.634157','2024-11-07 08:39:37.634157','amudhan1998@gmail.com','amudhan1998@gmail.com'),(2,NULL,8,0.181818,11,2,NULL,NULL,NULL,2,NULL,5,2,6,1,0.166667,10,NULL,0.2,5,1,343,99,'2024-11-07 20:21:25.954701','2024-11-07 20:21:25.954701','amudhan1998@gmail.com','amudhan1998@gmail.com'),(2,2,3,0.375,8,3,NULL,NULL,NULL,1,NULL,7,NULL,4,1,0.25,4,NULL,0.5,4,2,344,2,'2024-11-06 01:04:39.816773','2024-11-08 02:22:25.341683','amudhan1998@gmail.com','amudhan1998@gmail.com'),(NULL,NULL,1,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL,1,NULL,NULL,NULL,NULL,344,3,'2024-11-08 02:21:53.689877','2024-11-08 02:21:53.689877','amudhan1998@gmail.com','amudhan1998@gmail.com'),(1,NULL,3,0.4,10,4,NULL,NULL,NULL,2,NULL,10,NULL,5,2,0.4,5,NULL,0.4,5,2,344,7,'2024-11-08 02:21:35.884269','2024-11-08 02:21:35.884269','amudhan1998@gmail.com','amudhan1998@gmail.com'),(2,NULL,1,NULL,3,NULL,NULL,NULL,NULL,1,NULL,NULL,NULL,NULL,NULL,NULL,2,NULL,NULL,3,NULL,344,10,'2024-11-08 02:20:27.921702','2024-11-08 02:20:27.921702','amudhan1998@gmail.com','amudhan1998@gmail.com'),(NULL,NULL,5,0.533333,15,8,NULL,NULL,NULL,4,NULL,18,NULL,6,2,0.333333,9,NULL,0.666667,9,6,344,22,'2024-11-08 02:21:00.920262','2024-11-08 02:21:00.920262','amudhan1998@gmail.com','amudhan1998@gmail.com'),(NULL,NULL,2,0.111111,9,1,NULL,NULL,NULL,3,NULL,3,NULL,7,1,0.142857,5,NULL,NULL,2,NULL,344,99,'2024-11-08 02:20:05.289733','2024-11-08 02:20:05.289733','amudhan1998@gmail.com','amudhan1998@gmail.com'),(NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL,370,2,'2025-01-04 20:11:37.316835','2025-01-04 20:11:37.316835','amudhan1998@gmail.com','amudhan1998@gmail.com'),(NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL,370,7,'2025-01-04 20:11:37.315323','2025-01-04 20:11:37.315323','amudhan1998@gmail.com','amudhan1998@gmail.com');
/*!40000 ALTER TABLE `basketball_box_score` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `game`
--

DROP TABLE IF EXISTS `game`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `game` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `sport_type` enum('BASKETBALL','FOOTBALL','BASEBALL','SWIM') NOT NULL,
  `game_status` enum('PENDING','LIVE','COMPLETE') NOT NULL,
  `start_date` datetime(6) NOT NULL,
  `end_date` datetime(6) DEFAULT NULL,
  `created_date` datetime(6) NOT NULL,
  `modified_date` datetime(6) NOT NULL,
  `created_by` varchar(255) NOT NULL,
  `modified_by` varchar(255) DEFAULT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=371 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;


--
-- Dumping data for table `game`
--

LOCK TABLES `game` WRITE;
/*!40000 ALTER TABLE `game` DISABLE KEYS */;
INSERT INTO `game` VALUES (2,'BASKETBALL','COMPLETE','2024-03-19 00:33:18.743765','2024-03-19 00:44:11.019980','2024-03-19 00:33:18.247680','2024-03-19 00:44:11.027168','amudhan1998@gmail.com','amudhan1998@gmail.com'),(33,'BASKETBALL','COMPLETE','2024-04-01 00:03:36.049613','2024-04-01 00:11:50.290166','2024-04-01 00:03:35.898427','2024-04-01 00:11:50.291235','amudhan1998@gmail.com','amudhan1998@gmail.com'),(35,'BASKETBALL','COMPLETE','2024-04-07 01:55:59.018795','2024-04-07 02:06:25.884899','2024-04-07 01:55:58.876790','2024-04-07 02:06:25.887913','amudhan1998@gmail.com','amudhan1998@gmail.com'),(45,'BASKETBALL','COMPLETE','2024-04-20 02:02:00.442352','2024-04-20 02:19:24.876683','2024-04-20 02:02:00.307539','2024-04-20 02:19:24.877749','amudhan1998@gmail.com','amudhan1998@gmail.com'),(181,'BASKETBALL','COMPLETE','2024-05-16 01:49:11.676112','2024-05-16 02:02:13.588010','2024-05-16 01:49:11.201963','2024-05-16 02:02:13.592918','amudhan1998@gmail.com','amudhan1998@gmail.com'),(223,'BASKETBALL','COMPLETE','2024-05-27 03:18:06.850652','2024-05-27 03:34:56.348126','2024-05-27 03:18:06.734410','2024-05-27 03:34:56.349165','amudhan1998@gmail.com','amudhan1998@gmail.com'),(224,'BASKETBALL','COMPLETE','2024-05-27 03:39:29.791507','2024-05-27 03:48:47.461105','2024-05-27 03:39:29.676537','2024-05-27 03:48:47.462623','amudhan1998@gmail.com','amudhan1998@gmail.com'),(319,'BASKETBALL','COMPLETE','2024-06-21 00:39:03.712106','2024-06-21 00:55:06.833817','2024-06-21 00:39:03.561914','2024-06-21 00:55:06.837807','amudhan1998@gmail.com','amudhan1998@gmail.com'),(328,'BASKETBALL','COMPLETE','2024-08-29 22:19:42.405902','2024-08-29 22:28:55.893089','2024-08-29 22:19:42.211541','2024-08-29 22:28:55.902903','amudhan1998@gmail.com','amudhan1998@gmail.com'),(329,'BASKETBALL','COMPLETE','2024-08-29 23:55:21.032283','2024-08-30 00:04:27.291187','2024-08-29 23:55:20.897665','2024-08-30 00:04:27.294893','amudhan1998@gmail.com','amudhan1998@gmail.com'),(340,'BASKETBALL','COMPLETE','2024-11-04 05:55:19.822594','2024-11-04 05:57:27.525363','2024-11-04 05:51:47.164282','2024-11-04 05:57:27.530098','amudhan1998@gmail.com','amudhan1998@gmail.com'),(341,'BASKETBALL','COMPLETE','2024-11-04 07:47:17.299153','2024-11-04 07:48:09.911384','2024-11-04 07:45:58.725793','2024-11-04 07:48:09.926286','amudhan1998@gmail.com','amudhan1998@gmail.com'),(342,'BASKETBALL','COMPLETE','2024-11-04 08:10:17.468920','2024-11-04 08:11:00.549391','2024-11-04 08:10:03.013734','2024-11-04 08:11:00.553302','amudhan1998@gmail.com','amudhan1998@gmail.com'),(343,'BASKETBALL','COMPLETE','2024-11-06 00:44:36.590113','2024-11-06 01:03:24.301449','2024-11-06 00:44:36.392830','2024-11-06 01:03:24.306290','amudhan1998@gmail.com','amudhan1998@gmail.com'),(344,'BASKETBALL','COMPLETE','2024-11-06 01:04:39.808630','2024-11-06 01:14:56.151068','2024-11-06 01:04:39.656050','2024-11-06 01:14:56.154780','amudhan1998@gmail.com','amudhan1998@gmail.com'),(370,'BASKETBALL','COMPLETE','2025-01-04 20:11:37.294023','2025-01-04 20:18:41.005201','2025-01-04 20:11:37.110145','2025-01-04 20:18:41.015792','amudhan1998@gmail.com','amudhan1998@gmail.com');
/*!40000 ALTER TABLE `game` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `livestream`
--

DROP TABLE IF EXISTS `livestream`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `livestream` (
  `url` varchar(255) DEFAULT NULL,
  `streamer` varchar(255) NOT NULL,
  `start_date` datetime(6) DEFAULT NULL,
  `end_date` datetime(6) DEFAULT NULL,
  `game_id` bigint NOT NULL,
  `created_date` datetime(6) NOT NULL,
  `modified_date` datetime(6) NOT NULL,
  PRIMARY KEY (`game_id`,`streamer`),
  CONSTRAINT `livestream_ibfk_1` FOREIGN KEY (`game_id`) REFERENCES `game` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

ALTER TABLE `game`
MODIFY COLUMN `sport_type` ENUM('BASKETBALL', 'FOOTBALL', 'BASEBALL', 'SWIM', 'PICKLEBALL') NOT NULL;

CREATE TABLE `pickleball_box_score` (
  `game_id` bigint NOT NULL,
  `player_id` bigint NOT NULL,

  `points_scored` int DEFAULT NULL,
  `serves_attempted` int DEFAULT NULL,
  `serves_made` int DEFAULT NULL,
  `service_errors` int DEFAULT NULL,
  `aces` int DEFAULT NULL,
  `return_errors` int DEFAULT NULL,
  `winners` int DEFAULT NULL,
  `unforced_errors` int DEFAULT NULL,
  `rallies_won` int DEFAULT NULL,
  `rallies_lost` int DEFAULT NULL,
  `net_errors` int DEFAULT NULL,
  `volley_winners` int DEFAULT NULL,

  `created_date` datetime(6) NOT NULL,
  `modified_date` datetime(6) NOT NULL,
  `created_by` varchar(255) NOT NULL,
  `modified_by` varchar(255) DEFAULT NULL,

  PRIMARY KEY (`game_id`, `player_id`),
  FOREIGN KEY (`player_id`) REFERENCES `player`(`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

--
-- Dumping data for table `livestream`
--

LOCK TABLES `livestream` WRITE;
/*!40000 ALTER TABLE `livestream` DISABLE KEYS */;
INSERT INTO `livestream` VALUES ('https://www.youtube.com/watch?v=u0oVenR8lFU','amudhan1998@gmail.com','2024-03-19 00:33:22.993000',NULL,2,'2024-03-19 00:33:21.770091','2024-03-19 00:33:21.770091'),('https://www.youtube.com/watch?v=JoOST4Qrk-A','amudhan1998@gmail.com','2024-04-01 00:04:08.456000',NULL,33,'2024-04-01 00:03:39.078160','2024-04-01 00:03:39.078160'),('https://www.youtube.com/watch?v=JV9U5catrbU','amudhan1998@gmail.com','2024-04-07 01:56:44.548000',NULL,35,'2024-04-07 01:56:01.857831','2024-04-07 01:56:01.857831'),('https://www.youtube.com/watch?v=UycWf6KDP1E','amudhan1998@gmail.com','2024-04-20 02:03:12.181000',NULL,45,'2024-04-20 02:02:00.541783','2024-04-20 02:02:00.541783'),('https://www.youtube.com/watch?v=dmFM-hGXq3w','amudhan1998@gmail.com','2024-05-16 01:51:22.338000',NULL,181,'2024-05-16 01:49:12.036021','2024-05-16 01:49:12.036021'),('https://www.youtube.com/watch?v=1adzIAQB7r8','amudhan1998@gmail.com','2024-05-27 03:20:43.095000',NULL,223,'2024-05-27 03:18:06.982210','2024-05-27 03:18:06.982210'),('https://www.youtube.com/watch?v=CBRIGndsBKY','amudhan1998@gmail.com','2024-05-27 03:42:06.058000',NULL,224,'2024-05-27 03:39:29.944356','2024-05-27 03:39:29.944356'),('https://www.youtube.com/watch?v=V_jfhrdhRH0','amudhan1998@gmail.com','2024-06-21 00:42:37.353000',NULL,319,'2024-06-21 00:39:03.870796','2024-06-21 00:39:03.870796'),('https://www.youtube.com/watch?v=gZwU-Q_WUP8','amudhan1998@gmail.com','2024-08-29 22:25:31.811000',NULL,328,'2024-08-29 22:19:42.584948','2024-08-29 22:19:42.584948'),('https://www.youtube.com/watch?v=0vGEqGRiN8I','amudhan1998@gmail.com','2024-08-30 00:01:10.412000',NULL,329,'2024-08-29 23:55:21.184986','2024-08-29 23:55:21.184986'),('https://www.youtube.com/watch?v=H6Q73issmLc','amudhan1998@gmail.com','2024-11-01 23:55:27.123000',NULL,340,'2024-11-04 05:55:37.275594','2024-11-04 05:55:37.275594'),('https://www.youtube.com/watch?v=5kYCv2oon64','amudhan1998@gmail.com','2024-11-01 23:56:27.123000',NULL,341,'2024-11-04 07:47:37.312123','2024-11-04 07:47:37.312123'),('https://www.youtube.com/watch?v=LZQ7CaCpoW4','amudhan1998@gmail.com','2024-11-01 23:59:27.123000',NULL,342,'2024-11-04 08:10:45.996484','2024-11-04 08:10:45.996484'),('https://www.youtube.com/watch?v=CY4J4ia2Ads','amudhan1998@gmail.com','2024-11-06 00:50:38.546000',NULL,343,'2024-11-06 00:44:36.777379','2024-11-06 00:44:36.777379'),('https://www.youtube.com/watch?v=qVQ1P2-b71s','amudhan1998@gmail.com','2024-11-06 01:10:41.744000',NULL,344,'2024-11-06 01:04:39.958227','2024-11-06 01:04:39.958227'),('https://www.youtube.com/watch?v=Ul0--8AV6Gg','amudhan1998@gmail.com','2025-01-04 20:18:42.150000',NULL,370,'2025-01-04 20:11:37.492237','2025-01-04 20:11:37.492237');
/*!40000 ALTER TABLE `livestream` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `player`
--

DROP TABLE IF EXISTS `player`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `player` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `age` int DEFAULT NULL,
  `height` float DEFAULT NULL,
  `weight` float DEFAULT NULL,
  `first_name` varchar(255) DEFAULT NULL,
  `last_name` varchar(255) DEFAULT NULL,
  `created_date` datetime(6) NOT NULL,
  `modified_date` datetime(6) NOT NULL,
  `created_by` varchar(255) DEFAULT NULL,
  `modified_by` varchar(255) DEFAULT NULL,
  `biography` varchar(1024) DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `created_by` (`created_by`)
) ENGINE=InnoDB AUTO_INCREMENT=100 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `player`
--

LOCK TABLES `player` WRITE;
/*!40000 ALTER TABLE `player` DISABLE KEYS */;
INSERT INTO `player` VALUES (2,23,60,30,'Amu','squirrel','2024-03-16 23:31:55.790416','2024-07-26 07:09:48.872013','amudhan1998@gmail.com','amudhan1998@gmail.com','Mizkif’s #1 fan'),(3,25,69,142,'Curry','rhinoceros','2024-03-19 00:16:43.643975','2024-05-24 22:31:35.195680','katherinesocool1998@gmail.com','katherinesocool1998@gmail.com',NULL),(5,25,24,20,'Michael','duck','2024-04-12 00:22:53.791155','2024-04-12 00:22:53.791155','michaelasekar@gmail.com','michaelasekar@gmail.com',NULL),(7,26,71,141,'FloorGeneral','duck','2024-04-19 14:36:19.363267','2024-11-01 19:40:13.224634','davidlee1217@gmail.com','davidlee1217@gmail.com','Aspiring colorectal or hepato-pancreato-biliary surgeon discovering solutions for unresectable cancer'),(8,18,24,33,'Bobby','duck','2024-04-20 00:46:49.290730','2024-04-20 00:46:49.290730','anthonyhu77@gmail.com','anthonyhu77@gmail.com',NULL),(10,25,70,148,'Berrit','duck','2024-05-01 01:32:24.110061','2024-05-01 01:32:24.110061','bzxiaxia@gmail.com','bzxiaxia@gmail.com',NULL),(18,25,180,180,'Kevin','duck','2024-05-15 16:26:18.048509','2024-05-15 16:26:18.048509','kevlee2198@gmail.com','kevlee2198@gmail.com',NULL),(19,20,40,157,'Anand','duck','2024-05-16 01:36:35.189339','2024-05-16 01:36:35.189339','anands2003@gmail.com','anands2003@gmail.com',NULL),(21,26,73,177,'Brian','duck','2024-05-21 12:38:18.053712','2024-05-29 08:18:15.470982','boocha999@gmail.com','boocha999@gmail.com',NULL),(22,26,71,155,'2way3level','duck','2024-05-27 02:57:32.930968','2024-08-30 04:59:17.955594','stephen.yang98@gmail.com','stephen.yang98@gmail.com','Pronouns: he/him'),(24,25,70,155,'Leon','duck','2024-05-27 02:57:47.371660','2024-05-27 02:57:47.371660','leonyu42@gmail.com','leonyu42@gmail.com',NULL),(26,23,69,120,'Kevin','duck','2024-05-27 22:19:30.515521','2024-05-27 22:19:30.515521','kevinli.kvn120@gmail.com','kevinli.kvn120@gmail.com',NULL),(31,28,67,160,'Nick','dog','2024-06-03 03:53:31.469602','2024-06-21 01:10:28.761426','nicholas.kato@gmail.com','nicholas.kato@gmail.com',NULL),(33,26,70,170,'Ray','duck','2024-06-12 18:30:38.415583','2024-06-12 18:30:38.415583','raywu99@gmail.com','raywu99@gmail.com',NULL),(36,0,NULL,NULL,'Deleted','User','2024-07-09 10:48:37.330814','2024-07-31 09:00:49.777881','ethaneast2022@gmail.com','ethaneast2022@gmail.com',NULL),(38,6,24,20,'Sal','duck','2024-07-11 18:36:37.300170','2024-07-11 18:36:37.300170','santasouth2013@gmail.com','santasouth2013@gmail.com',NULL),(57,25,24,20,'Crodie','duck','2024-10-15 22:42:38.900942','2024-10-15 22:42:38.900942','playgroundsocool@gmail.com','playgroundsocool@gmail.com',NULL),(97,25,24,20,'Robbie','duck','2024-10-30 16:48:26.151909','2024-10-30 16:48:26.151909','bobbyjordanwastaken@gmail.com','bobbyjordanwastaken@gmail.com',NULL),(98,25,24,30,'Nathan','duck','2024-10-31 20:03:20.320755','2024-10-31 20:03:20.320755','winstonwest2022@gmail.com','winstonwest2022@gmail.com',NULL),(99,25,24,20,'Will','duck','2024-11-01 01:08:30.683067','2024-11-01 01:08:30.683067','zwlwilliamzha@gmail.com','zwlwilliamzha@gmail.com',NULL);
/*!40000 ALTER TABLE `player` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `team`
--

DROP TABLE IF EXISTS `team`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `team` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `name` varchar(255) DEFAULT NULL,
  `description` varchar(255) DEFAULT NULL,
  `created_date` datetime(6) NOT NULL,
  `modified_date` datetime(6) NOT NULL,
  `created_by` varchar(255) NOT NULL,
  `modified_by` varchar(255) DEFAULT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `team`
--

LOCK TABLES `team` WRITE;
/*!40000 ALTER TABLE `team` DISABLE KEYS */;
/*!40000 ALTER TABLE `team` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `team_instance`
--

DROP TABLE IF EXISTS `team_instance`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `team_instance` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `name` varchar(255) DEFAULT NULL,
  `description` varchar(255) DEFAULT NULL,
  `game_id` bigint NOT NULL,
  `team_id` bigint DEFAULT NULL,
  `attributes` varchar(255) DEFAULT NULL,
  `created_date` datetime(6) NOT NULL,
  `modified_date` datetime(6) NOT NULL,
  `created_by` varchar(255) NOT NULL,
  `modified_by` varchar(255) DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `game_id` (`game_id`),
  KEY `team_id` (`team_id`),
  CONSTRAINT `team_instance_ibfk_1` FOREIGN KEY (`game_id`) REFERENCES `game` (`id`),
  CONSTRAINT `team_instance_ibfk_2` FOREIGN KEY (`team_id`) REFERENCES `team` (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=741 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `team_instance`
--

LOCK TABLES `team_instance` WRITE;
/*!40000 ALTER TABLE `team_instance` DISABLE KEYS */;
INSERT INTO `team_instance` VALUES (3,'team 2','meh',2,NULL,'null','2024-03-19 00:33:18.281731','2024-03-19 00:33:18.281731','amudhan1998@gmail.com','amudhan1998@gmail.com'),(4,'team 1','meh',2,NULL,'null','2024-03-19 00:33:18.305666','2024-03-19 00:33:18.305666','amudhan1998@gmail.com','amudhan1998@gmail.com'),(65,'team 1','meh',33,NULL,'null','2024-04-01 00:03:35.912072','2024-04-01 00:03:35.912072','amudhan1998@gmail.com','amudhan1998@gmail.com'),(66,'team 2','meh',33,NULL,'null','2024-04-01 00:03:35.925771','2024-04-01 00:03:35.925771','amudhan1998@gmail.com','amudhan1998@gmail.com'),(69,'team 2','meh',35,NULL,'null','2024-04-07 01:55:58.878215','2024-04-07 01:55:58.878215','amudhan1998@gmail.com','amudhan1998@gmail.com'),(70,'team 1','meh',35,NULL,'null','2024-04-07 01:55:58.883626','2024-04-07 01:55:58.883626','amudhan1998@gmail.com','amudhan1998@gmail.com'),(89,'team 2','meh',45,NULL,'null','2024-04-20 02:02:00.309878','2024-04-20 02:02:00.309878','amudhan1998@gmail.com','amudhan1998@gmail.com'),(90,'team 1','meh',45,NULL,'null','2024-04-20 02:02:00.312885','2024-04-20 02:02:00.312885','amudhan1998@gmail.com','amudhan1998@gmail.com'),(361,'team 1','20true-19(TYPYRYSY',181,NULL,'null','2024-05-16 01:49:11.229273','2024-05-16 01:49:11.229273','amudhan1998@gmail.com','amudhan1998@gmail.com'),(362,'team 2',')2(TYPYRYSY)',181,NULL,'null','2024-05-16 01:49:11.232710','2024-05-16 01:49:11.232710','amudhan1998@gmail.com','amudhan1998@gmail.com'),(445,'team 2',')21(TYPYRYSY)2(TYPYRYSY)',223,NULL,'null','2024-05-27 03:18:06.736406','2024-05-27 03:18:06.736406','amudhan1998@gmail.com','amudhan1998@gmail.com'),(446,'team 1','20true-24(TYPYRYSY)22(TYPYRYSY',223,NULL,'null','2024-05-27 03:18:06.737555','2024-05-27 03:18:06.737555','amudhan1998@gmail.com','amudhan1998@gmail.com'),(447,'team 2','22(TYPYRYSY)21(TYPYRYSY)',224,NULL,'null','2024-05-27 03:39:29.677916','2024-05-27 03:39:29.677916','amudhan1998@gmail.com','amudhan1998@gmail.com'),(448,'team 1','20true-24(TYPYRYSY)2(TYPYRYSY)',224,NULL,'null','2024-05-27 03:39:29.679051','2024-05-27 03:39:29.679051','amudhan1998@gmail.com','amudhan1998@gmail.com'),(637,'team 1','20true-7(TYPYRYSY)8(TYPYRYSY)21(T000000PYRYSY)3(T000000P',319,NULL,'null','2024-06-21 00:39:03.575185','2024-06-21 00:39:03.575185','amudhan1998@gmail.com','amudhan1998@gmail.com'),(638,'team 2','000000R000000SFF6900)22(TF6F9DBPYRYSY)2(TYPYRYSY)',319,NULL,'null','2024-06-21 00:39:03.581722','2024-06-21 00:39:03.581722','amudhan1998@gmail.com','amudhan1998@gmail.com'),(655,'team 2','8(TYPYRYSY)',328,NULL,'null','2024-08-29 22:19:42.233840','2024-08-29 22:19:42.233840','amudhan1998@gmail.com','amudhan1998@gmail.com'),(656,'team 1','11false-2(TYPYRYSY)',328,NULL,'null','2024-08-29 22:19:42.251253','2024-08-29 22:19:42.251253','amudhan1998@gmail.com','amudhan1998@gmail.com'),(657,'team 2','3(TYPYRYSY)',329,NULL,'null','2024-08-29 23:55:20.900261','2024-08-29 23:55:20.900261','amudhan1998@gmail.com','amudhan1998@gmail.com'),(658,'team 1','11false-2(TYPYRYSY)',329,NULL,'null','2024-08-29 23:55:20.903108','2024-08-29 23:55:20.903108','amudhan1998@gmail.com','amudhan1998@gmail.com'),(679,'team 1','21-YYYY',340,NULL,'null','2024-11-04 05:51:47.169598','2024-11-04 05:51:47.169598','amudhan1998@gmail.com','amudhan1998@gmail.com'),(680,'team 2','YYYY',340,NULL,'null','2024-11-04 05:51:47.177048','2024-11-04 05:51:47.177048','amudhan1998@gmail.com','amudhan1998@gmail.com'),(681,'team 2','YYYY',341,NULL,'null','2024-11-04 07:45:58.876313','2024-11-04 07:45:58.876313','amudhan1998@gmail.com','amudhan1998@gmail.com'),(682,'team 1','21-YYYY',341,NULL,'null','2024-11-04 07:45:58.888423','2024-11-04 07:45:58.888423','amudhan1998@gmail.com','amudhan1998@gmail.com'),(683,'team 1','21-YYYY',342,NULL,'null','2024-11-04 08:10:03.018121','2024-11-04 08:10:03.018121','amudhan1998@gmail.com','amudhan1998@gmail.com'),(684,'team 2','YYYY',342,NULL,'null','2024-11-04 08:10:03.022843','2024-11-04 08:10:03.022843','amudhan1998@gmail.com','amudhan1998@gmail.com'),(685,'team 1','21true-2(TYP',343,NULL,'null','2024-11-06 00:44:36.419353','2024-11-06 00:44:36.419353','amudhan1998@gmail.com','amudhan1998@gmail.com'),(686,'team 2','YRYSY)',343,NULL,'null','2024-11-06 00:44:36.435597','2024-11-06 00:44:36.435597','amudhan1998@gmail.com','amudhan1998@gmail.com'),(687,'team 1','21true-2(TYP',344,NULL,'null','2024-11-06 01:04:39.659559','2024-11-06 01:04:39.659559','amudhan1998@gmail.com','amudhan1998@gmail.com'),(688,'team 2','YRYSY)',344,NULL,'null','2024-11-06 01:04:39.662834','2024-11-06 01:04:39.662834','amudhan1998@gmail.com','amudhan1998@gmail.com'),(739,'team 1','21true-7(TYPYRYSY)',370,NULL,'null','2025-01-04 20:11:37.126053','2025-01-04 20:11:37.126053','amudhan1998@gmail.com','amudhan1998@gmail.com'),(740,'team 2','2(TYPYRYSY)',370,NULL,'null','2025-01-04 20:11:37.139601','2025-01-04 20:11:37.139601','amudhan1998@gmail.com','amudhan1998@gmail.com');
/*!40000 ALTER TABLE `team_instance` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `team_instance_player`
--

DROP TABLE IF EXISTS `team_instance_player`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `team_instance_player` (
  `player_id` bigint NOT NULL,
  `team_instance_id` bigint NOT NULL,
  PRIMARY KEY (`player_id`,`team_instance_id`),
  KEY `team_instance_id` (`team_instance_id`),
  CONSTRAINT `team_instance_player_ibfk_1` FOREIGN KEY (`player_id`) REFERENCES `player` (`id`),
  CONSTRAINT `team_instance_player_ibfk_2` FOREIGN KEY (`team_instance_id`) REFERENCES `team_instance` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `team_instance_player`
--

LOCK TABLES `team_instance_player` WRITE;
/*!40000 ALTER TABLE `team_instance_player` DISABLE KEYS */;
INSERT INTO `team_instance_player` VALUES (3,3),(2,4),(2,65),(3,66),(3,69),(2,70),(3,89),(8,89),(2,90),(7,90),(2,361),(19,362),(21,445),(24,445),(2,446),(22,446),(22,447),(24,447),(2,448),(21,448),(2,637),(7,637),(22,637),(3,638),(8,638),(21,638),(8,655),(2,656),(3,657),(2,658),(2,679),(3,679),(7,679),(10,680),(22,680),(99,680),(10,681),(22,681),(99,681),(2,682),(3,682),(7,682),(2,683),(3,683),(7,683),(10,684),(22,684),(99,684),(2,685),(3,685),(7,685),(10,686),(22,686),(99,686),(2,687),(3,687),(7,687),(10,688),(22,688),(99,688),(2,739),(7,740);
/*!40000 ALTER TABLE `team_instance_player` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `team_player`
--

DROP TABLE IF EXISTS `team_player`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `team_player` (
  `player_id` bigint NOT NULL,
  `team_id` bigint NOT NULL,
  PRIMARY KEY (`player_id`,`team_id`),
  KEY `team_id` (`team_id`),
  CONSTRAINT `team_player_ibfk_1` FOREIGN KEY (`player_id`) REFERENCES `player` (`id`),
  CONSTRAINT `team_player_ibfk_2` FOREIGN KEY (`team_id`) REFERENCES `team` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `team_player`
--

LOCK TABLES `team_player` WRITE;
/*!40000 ALTER TABLE `team_player` DISABLE KEYS */;
/*!40000 ALTER TABLE `team_player` ENABLE KEYS */;
UNLOCK TABLES;
SET @@SESSION.SQL_LOG_BIN = @MYSQLDUMP_TEMP_LOG_BIN;
/*!40103 SET TIME_ZONE=@OLD_TIME_ZONE */;

/*!40101 SET SQL_MODE=@OLD_SQL_MODE */;
/*!40014 SET FOREIGN_KEY_CHECKS=@OLD_FOREIGN_KEY_CHECKS */;
/*!40014 SET UNIQUE_CHECKS=@OLD_UNIQUE_CHECKS */;
/*!40101 SET CHARACTER_SET_CLIENT=@OLD_CHARACTER_SET_CLIENT */;
/*!40101 SET CHARACTER_SET_RESULTS=@OLD_CHARACTER_SET_RESULTS */;
/*!40101 SET COLLATION_CONNECTION=@OLD_COLLATION_CONNECTION */;
/*!40111 SET SQL_NOTES=@OLD_SQL_NOTES */;

-- Dump completed on 2025-01-26 20:45:06
