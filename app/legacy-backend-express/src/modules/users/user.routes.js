const { Router } = require("express");
const userController = require("./user.controller");
const authenticate = require("../../shared/middlewares/auth.middleware");
const authorize = require("../../shared/middlewares/roles.middleware");

const router = Router();

router.use(authenticate, authorize("ADMIN"));

router.get("/", userController.getUsers);

module.exports = router;
