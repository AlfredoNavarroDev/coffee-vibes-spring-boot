const platformNoteService = require("./platform-note.service");

const getNotes = async (req, res) => {
  const notes = await platformNoteService.getNotes();
  res.json({ success: true, data: notes });
};

const createNote = async (req, res) => {
  const note = await platformNoteService.createNote(req.user.id, req.body);
  res.status(201).json({ success: true, data: note, message: "Anotación registrada" });
};

module.exports = { getNotes, createNote };
