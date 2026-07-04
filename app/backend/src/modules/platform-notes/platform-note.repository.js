const prisma = require("../../config/database");

const findAll = () => {
  return prisma.platformNote.findMany({
    include: {
      author: {
        select: { id: true, name: true, email: true, role: true },
      },
    },
    orderBy: { createdAt: "desc" },
  });
};

const create = (data) => {
  return prisma.platformNote.create({
    data,
    include: {
      author: {
        select: { id: true, name: true, email: true, role: true },
      },
    },
  });
};

module.exports = { findAll, create };
