const { Router } = require("express");
const { body } = require("express-validator");
const platformNoteController = require("./platform-note.controller");
const authenticate = require("../../shared/middlewares/auth.middleware");
const authorize = require("../../shared/middlewares/roles.middleware");
const validate = require("../../shared/validators/validate");

const router = Router();

router.use(authenticate, authorize("ADMIN"));

router.get("/", platformNoteController.getNotes);

router.post(
  "/",
  [
    body("title").trim().notEmpty().withMessage("Título requerido"),
    body("content").trim().notEmpty().withMessage("Contenido requerido"),
    body("severity")
      .optional()
      .isIn(["INFO", "WARNING", "CRITICAL"])
      .withMessage("Severidad inválida"),
    validate,
  ],
  platformNoteController.createNote
);

module.exports = router;
