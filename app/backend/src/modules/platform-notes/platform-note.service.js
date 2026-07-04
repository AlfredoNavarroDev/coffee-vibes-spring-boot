const platformNoteRepository = require("./platform-note.repository");

const getNotes = async () => {
  return platformNoteRepository.findAll();
};

const createNote = async (authorId, data) => {
  return platformNoteRepository.create({
    authorId,
    title: data.title,
    content: data.content,
    severity: data.severity || "INFO",
  });
};

module.exports = { getNotes, createNote };
